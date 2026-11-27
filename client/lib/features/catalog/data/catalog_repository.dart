import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/backend/backend_controller.dart';
import '../../../core/backend/local_api_auth.dart';
import '../../../core/backend/local_api_client.dart';
import '../../../core/backend/local_api_exception.dart';
import '../model/work_models.dart';
import 'work_detail_cache.dart';

export '../../../core/backend/local_api_exception.dart' show CatalogException;

/// 搜索与详情依赖的接口。
///
/// 页面和 controller 只认这个接口，测试时可替换成假实现，不需要起后端。
abstract interface class CatalogRepository {
  Future<WorkSearchPage> search({
    required String keyword,
    required WorkType type,
    int current = 1,
    int pageSize = 20,
    Set<String> sources = const <String>{},
    List<String> tagsInclude = const <String>[],
  });

  Future<List<CatalogSource>> listSources(WorkType type);

  Future<WorkDetail> loadDetail({
    required String url,
    required String title,
    WorkType type = WorkType.anime,
  });

  /// 吐槽分页：详情页切到「吐槽」后按页加载。
  Future<AnimeCommentPage> loadAnimeComments({
    required int subjectId,
    int offset = 0,
    int limit = 20,
  });

  /// 作品角色表；一次取完，不分页。
  Future<List<AnimeCharacter>> loadAnimeCharacters(int subjectId);

  /// 把外部图片换成后端图片代理地址。
  ///
  /// Bangumi 图床在部分网络下不可达，走后端代理可以复用同一套代理/镜像配置，
  /// 也避免 Flutter 直连图片时绕过应用内的网络设置。
  String imageProxyUrl(String url);

  /// 流式探测播放源；取消订阅时自动断开连接。
  ///
  /// [detailUrl] 是用户当前打开作品的页面地址。带上它后端可以直接探测该来源，
  /// 不依赖按标题搜索的排名；只有 Bangumi 等非脚本页面才退回按标题搜索。
  Stream<SourceProbe> probeSources({
    required String title,
    required WorkType type,
    String? detailUrl,
  });

  /// 把远端媒体地址包装成本地媒体的代理地址。
  ///
  /// 随包 libmpv 对部分 HTTPS 站点握手失败，统一走本地代理既能避开这个问题，
  /// 也能把 Referer 交给后端补上，播放层不需要知道站点的防盗链规则。
  String mediaProxyUrl(String url, {String? refererHost, String? source});

  /// 打开本机可见浏览器窗口，让用户完成滑块/点选等人机验证。
  Future<CaptchaSession> startVerification({
    required String source,
    required String url,
  });

  /// 用户在浏览器窗口里完成后调用，后端保存该站点的 Cookie。
  Future<CaptchaSession> completeVerification(String id);

  /// 轮询验证窗口是否仍然打开。
  Future<CaptchaSession> verificationStatus(String id);

  /// 取消验证并关闭浏览器窗口。
  Future<void> cancelVerification(String id);

  Future<List<String>> hotKeywords();
}

final Provider<CatalogRepository> catalogRepositoryProvider =
    Provider<CatalogRepository>(
      (ref) => HttpCatalogRepository(
        client: ref.watch(localApiClientProvider),
        detailCache: ref.watch(workDetailCacheStoreProvider),
      ),
    );

/// 直接调用本地 Spring Boot 的实现。
class HttpCatalogRepository implements CatalogRepository {
  HttpCatalogRepository({required this.client, this.detailCache});

  final LocalApiClient client;

  /// 详情快照：用于下次打开时先出内容，写失败不影响本次结果。
  final WorkDetailCacheStore? detailCache;

  Future<dynamic> _request(
    String method,
    String path, {
    Map<String, String>? query,
    Object? body,
    Duration timeout = const Duration(seconds: 30),
  }) {
    return client.request(
      method,
      path,
      query: query,
      body: body,
      timeout: timeout,
    );
  }

  @override
  Future<WorkSearchPage> search({
    required String keyword,
    required WorkType type,
    int current = 1,
    int pageSize = 20,
    Set<String> sources = const <String>{},
    List<String> tagsInclude = const <String>[],
  }) async {
    final data = await _request(
      'POST',
      '/search/type',
      body: <String, Object>{
        'searchText': keyword,
        'type': type.value,
        'current': current,
        'pageSize': pageSize,
        if (sources.isNotEmpty) 'sources': sources.toList(),
        // 标签搜索走统一筛选条件，后端按 Bangumi filter.tag 查询，不当关键字用。
        if (tagsInclude.isNotEmpty)
          'filters': <String, Object>{'tagsInclude': tagsInclude},
      },
      // 脚本源需要访问外部站点，留足时间，但不要把界面卡死在无限等待。
      timeout: const Duration(seconds: 90),
    );
    final map = data is Map<String, dynamic> ? data : <String, dynamic>{};
    final items = (map['dataList'] as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(WorkItem.fromJson)
        .toList();
    final quality = map['quality'] is Map<String, dynamic>
        ? map['quality'] as Map<String, dynamic>
        : const <String, dynamic>{};
    final sourceWarnings =
        (quality['degradedSources'] as List<dynamic>? ?? <dynamic>[])
            .whereType<Map<String, dynamic>>()
            .map(SearchSourceHealth.fromJson)
            .where((item) => item.name.isNotEmpty)
            .toList();
    return WorkSearchPage(
      items: items,
      total: (map['total'] as num?)?.toInt() ?? 0,
      current: current,
      pageSize: pageSize,
      sourceWarnings: sourceWarnings,
    );
  }

  @override
  Future<List<CatalogSource>> listSources(WorkType type) async {
    final data = await _request(
      'GET',
      '/search/sources',
      query: <String, String>{'type': type.value},
      timeout: const Duration(seconds: 15),
    );
    return (data as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(
          (item) => CatalogSource(
            name: item['name'] as String? ?? '',
            displayName: item['displayName'] as String? ?? '',
          ),
        )
        .where((item) => item.name.isNotEmpty)
        .toList();
  }

  @override
  Future<WorkDetail> loadDetail({
    required String url,
    required String title,
    WorkType type = WorkType.anime,
  }) async {
    final data = await _request(
      'GET',
      '/work/detail',
      query: <String, String>{'url': url, 'title': title, 'type': type.value},
      timeout: const Duration(seconds: 60),
    );
    if (data is! Map<String, dynamic>) {
      throw const CatalogException('作品详情格式不正确');
    }
    // 先写快照再解析：解析失败也不影响下次先显示旧内容。
    unawaited(
      detailCache?.save(url: url, title: title, type: type, data: data),
    );
    return WorkDetail.fromJson(data);
  }

  @override
  Future<AnimeCommentPage> loadAnimeComments({
    required int subjectId,
    int offset = 0,
    int limit = 20,
  }) async {
    final data = await _request(
      'GET',
      '/work/anime/comments',
      query: <String, String>{
        'subjectId': '$subjectId',
        'offset': '$offset',
        'limit': '$limit',
      },
      // 吐槽要回源 Bangumi，网络差时留足重试空间，但不要无限等待。
      timeout: const Duration(seconds: 30),
    );
    if (data is! Map<String, dynamic>) {
      throw const CatalogException('吐槽列表格式不正确');
    }
    return AnimeCommentPage.fromJson(data);
  }

  @override
  Future<List<AnimeCharacter>> loadAnimeCharacters(int subjectId) async {
    final data = await _request(
      'GET',
      '/work/anime/characters',
      query: <String, String>{'subjectId': '$subjectId'},
      timeout: const Duration(seconds: 30),
    );
    return (data as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(AnimeCharacter.fromJson)
        .toList();
  }

  @override
  String imageProxyUrl(String url) {
    if (url.isEmpty || !url.startsWith('http')) {
      return url;
    }
    return client.uri('/image/proxy', <String, String>{'src': url}).toString();
  }

  @override
  Stream<SourceProbe> probeSources({
    required String title,
    required WorkType type,
    String? detailUrl,
  }) async* {
    final http = HttpClient()..connectionTimeout = const Duration(seconds: 5);
    try {
      final request = await http
          .getUrl(
            client.uri('/work/sources/stream', <String, String>{
              'title': title,
              'type': type.value,
              if (detailUrl != null && detailUrl.isNotEmpty) 'url': detailUrl,
            }),
          )
          .timeout(const Duration(seconds: 10));
      request.headers.set(HttpHeaders.acceptHeader, 'text/event-stream');
      final token = LocalApiAuth.token;
      if (token != null) {
        request.headers.set(LocalApiAuth.tokenHeader, token);
      }
      final response = await request.close();
      if (response.statusCode != HttpStatus.ok) {
        throw CatalogException('播放源探测失败（HTTP ${response.statusCode}）');
      }
      var pending = '';
      await for (final chunk in response.transform(utf8.decoder)) {
        pending += chunk;
        var boundary = pending.indexOf('\n\n');
        while (boundary >= 0) {
          final block = pending.substring(0, boundary);
          pending = pending.substring(boundary + 2);
          final payload = block
              .split(RegExp(r'\r?\n'))
              .where((line) => line.startsWith('data:'))
              .map((line) => line.substring(5).trimLeft())
              .join('\n');
          if (payload.isNotEmpty) {
            final decoded = jsonDecode(payload);
            if (decoded is Map<String, dynamic>) {
              yield SourceProbe.fromJson(decoded);
            }
          }
          boundary = pending.indexOf('\n\n');
        }
      }
    } on SocketException catch (error) {
      throw CatalogException('无法连接播放源探测服务', detail: error.message);
    } on FormatException {
      throw const CatalogException('播放源返回了无法解析的数据');
    } finally {
      http.close(force: true);
    }
  }

  @override
  String mediaProxyUrl(String url, {String? refererHost, String? source}) {
    if (url.isEmpty) {
      return url;
    }
    return client.uri('/media/proxy', <String, String>{
      'src': url,
      if (refererHost != null && refererHost.isNotEmpty) 'referer': refererHost,
      // 带上来来源脚本，后端按该脚本声明的白名单放行代理请求，
      // 而不是所有已安装脚本主机的并集。
      if (source != null && source.isNotEmpty) 'source': source,
    }).toString();
  }

  @override
  Future<CaptchaSession> startVerification({
    required String source,
    required String url,
  }) async {
    final data = await _request(
      'POST',
      '/search/captcha/sessions',
      body: <String, Object>{'source': source, 'url': url},
      timeout: const Duration(seconds: 30),
    );
    if (data is! Map<String, dynamic>) {
      throw const CatalogException('验证窗口返回了无法识别的数据');
    }
    return CaptchaSession.fromJson(data);
  }

  @override
  Future<CaptchaSession> completeVerification(String id) async {
    final data = await _request(
      'POST',
      '/search/captcha/sessions/$id/complete',
      timeout: const Duration(seconds: 30),
    );
    if (data is! Map<String, dynamic>) {
      throw const CatalogException('验证结果返回了无法识别的数据');
    }
    return CaptchaSession.fromJson(data);
  }

  @override
  Future<CaptchaSession> verificationStatus(String id) async {
    final data = await _request(
      'GET',
      '/search/captcha/sessions/$id',
      timeout: const Duration(seconds: 15),
    );
    if (data is! Map<String, dynamic>) {
      throw const CatalogException('验证状态返回了无法识别的数据');
    }
    return CaptchaSession.fromJson(data);
  }

  @override
  Future<void> cancelVerification(String id) async {
    await _request(
      'DELETE',
      '/search/captcha/sessions/$id',
      timeout: const Duration(seconds: 15),
    );
  }

  @override
  Future<List<String>> hotKeywords() async {
    try {
      final data = await _request(
        'GET',
        '/search/hot',
        query: const <String, String>{'limit': '8'},
        timeout: const Duration(seconds: 8),
      );
      return (data as List<dynamic>? ?? <dynamic>[])
          .whereType<Map<String, dynamic>>()
          .map((item) => item['keyword'] as String? ?? '')
          .where((item) => item.isNotEmpty)
          .toList();
    } on CatalogException {
      // 热门词只是首页辅助信息，失败时返回空列表，不影响搜索。
      return const <String>[];
    }
  }
}
