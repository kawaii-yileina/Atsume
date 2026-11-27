import 'dart:async';
import 'dart:convert';
import 'dart:io';

import '../logging/app_logger.dart';
import 'backend_exception.dart';
import 'backend_paths.dart';
import 'backend_service.dart';
import 'local_api_auth.dart';
import 'local_api_exception.dart';

/// 本地 Spring Boot JSON 接口的共用客户端。
///
/// 搜索、图库、收藏等页面都通过这里请求 `127.0.0.1`，统一处理超时、HTTP 状态码、
/// 业务错误码和 JSON 解码，避免每个仓库各写一套。页面拿到的异常始终是
/// [CatalogException]，可以直接展示其中的中文消息。
///
/// 客户端还负责两件启动相关的事：
/// 1. 端口在每次请求时从后端进程读取，避免默认端口被占用后仍指向旧端口；
/// 2. 首次请求前等待本地服务就绪，启动窗口内页面显示加载状态，而不是连接失败。
class LocalApiClient {
  const LocalApiClient({this.port, this.backend, this.ensureReady});

  /// 固定端口，用于单元测试和没有后端进程句柄的场景。
  final int? port;

  /// 后端进程句柄：实际端口由启动结果决定，可能回退到系统分配的空闲端口。
  final BackendService? backend;

  /// 等待本地服务就绪；为空表示调用方自己保证服务可用。
  final Future<void> Function()? ensureReady;

  int get effectivePort => backend?.port ?? port ?? BackendPaths.defaultPort;

  Uri uri(String path, [Map<String, String>? query]) {
    return Uri(
      scheme: 'http',
      host: '127.0.0.1',
      port: effectivePort,
      path: '/api$path',
      queryParameters: query?.isEmpty == true ? null : query,
    );
  }

  /// 把后端返回的相对图片/媒体地址补成本地绝对地址。
  ///
  /// 图片代理默认返回 `/api/image/proxy?...`。Flutter 的 `Image.network`
  /// 会用 `Uri.base`（桌面端是文件路径）解析相对地址，导致图片直接裂开，
  /// 所以任何来自后端的相对地址都要在这里补上主机与端口。
  String absoluteUrl(String url) {
    if (url.isEmpty || !url.startsWith('/') || url.startsWith('//')) {
      return url;
    }
    final parsed = Uri.parse(url);
    return Uri(
      scheme: 'http',
      host: '127.0.0.1',
      port: effectivePort,
      path: parsed.path,
      query: parsed.hasQuery ? parsed.query : null,
    ).toString();
  }

  /// 启动窗口内先等服务就绪。
  ///
  /// 不能把连接失败直接抛给页面：后端还在迁移数据库时，任何一次请求都会失败，
  /// 用户看到的是“无法连接本地服务”，与真正启动失败无法区分。
  Future<void> _waitUntilReady() async {
    final gate = ensureReady;
    if (gate == null || backend?.isReady == true) {
      return;
    }
    try {
      await gate();
    } on BackendException catch (error) {
      throw CatalogException(
        '本地服务没有启动成功',
        detail: error.detail ?? error.message,
      );
    }
  }

  Future<dynamic> request(
    String method,
    String path, {
    Map<String, String>? query,
    Object? body,
    Duration timeout = const Duration(seconds: 30),
  }) async {
    await _waitUntilReady();
    final HttpClient client = HttpClient()
      ..connectionTimeout = const Duration(seconds: 5);
    final stopwatch = Stopwatch()..start();
    try {
      final request = await client
          .openUrl(method, uri(path, query))
          .timeout(const Duration(seconds: 8));
      request.headers.set(HttpHeaders.acceptHeader, 'application/json');
      final token = LocalApiAuth.token;
      if (token != null) {
        request.headers.set(LocalApiAuth.tokenHeader, token);
      }
      if (body != null) {
        request.headers.contentType = ContentType(
          'application',
          'json',
          charset: 'utf-8',
        );
        request.add(utf8.encode(jsonEncode(body)));
      }
      final response = await request.close().timeout(timeout);
      final text = await utf8.decoder.bind(response).join().timeout(timeout);
      if (response.statusCode != HttpStatus.ok) {
        AppLogger.instance.warn(
          '本地接口 HTTP ${response.statusCode}：$method $path '
          '(${stopwatch.elapsedMilliseconds}ms)',
        );
        throw CatalogException(
          '本地服务返回 HTTP ${response.statusCode}',
          detail: text.isEmpty ? null : _shorten(text),
        );
      }
      final decoded = jsonDecode(text);
      if (decoded is! Map<String, dynamic>) {
        AppLogger.instance.warn('本地接口返回结构无法识别：$method $path');
        throw const CatalogException('本地服务返回了无法识别的数据');
      }
      final code = decoded['code'];
      if (code != 0) {
        final message = decoded['message'] as String?;
        AppLogger.instance.warn(
          '本地接口业务错误：$method $path code=$code '
          '(${stopwatch.elapsedMilliseconds}ms)',
        );
        throw CatalogException(
          message == null || message.isEmpty ? '查询失败' : message,
          code: code is num ? code.toInt() : null,
        );
      }
      AppLogger.instance.debug(
        '本地接口 $method $path -> ok (${stopwatch.elapsedMilliseconds}ms)',
      );
      return decoded['data'];
    } on TimeoutException {
      AppLogger.instance.warn(
        '本地接口超时：$method $path (${stopwatch.elapsedMilliseconds}ms)',
      );
      throw const CatalogException(
        '等待本地服务超时',
        detail: '来源响应较慢，可以稍后重试，或减少来源数量。',
      );
    } on SocketException catch (error) {
      AppLogger.instance.warn('无法连接本地服务：$method $path', error: error.message);
      throw CatalogException('无法连接本地服务', detail: error.message);
    } on IOException catch (error) {
      // 响应头被截断、连接中途重置会抛 HttpException（IOException 子类）。
      // 不转换成 CatalogException 的话，界面会直接显示英文异常，观看进度补写也会变成未处理错误。
      AppLogger.instance.warn('本地接口连接中断：$method $path', error: error.toString());
      throw const CatalogException(
        '本地服务连接中断',
        detail: '请稍后重试；如果持续出现，请重新打开 Atsume。',
      );
    } on FormatException {
      AppLogger.instance.warn('本地接口返回无法解析的数据：$method $path');
      throw const CatalogException('本地服务返回了无法解析的数据');
    } finally {
      client.close(force: true);
    }
  }
}

String _shorten(String text) {
  final oneLine = text.replaceAll(RegExp(r'\s+'), ' ').trim();
  return oneLine.length <= 200 ? oneLine : '${oneLine.substring(0, 200)}…';
}
