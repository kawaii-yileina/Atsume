import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:path/path.dart' as p;

/// 关闭上一次异常退出遗留的后端进程。
///
/// 后端启动时会在数据目录写 `backend.json`，内容包括 pid、实际端口和一次性
/// 关闭密钥。访问令牌每次启动都不同，新进程无法用令牌和旧进程通信，所以清理
/// 依赖文件里的关闭密钥：调用 `POST /api/system/shutdown`，让旧进程自己走正常
/// 关闭流程退出，而不是按 pid 强杀（pid 可能已经被其它程序复用）。
class LeftoverBackendReaper {
  const LeftoverBackendReaper({
    required this.dataDir,
    this.onNote,
    this.releaseTimeout = const Duration(seconds: 5),
  });

  /// 与后端 `atsume.local-api.instance-file` 的默认值保持一致。
  static const String instanceFileName = 'backend.json';

  static const String shutdownKeyHeader = 'X-Atsume-Shutdown-Key';

  final String dataDir;

  /// 清理过程的说明文字；为空时静默执行。
  final void Function(String message)? onNote;

  /// 等待旧后端释放端口的时长；测试里可以缩短。
  final Duration releaseTimeout;

  /// 执行清理。返回 null 表示可以继续启动；返回字符串表示必须中止启动。
  Future<String?> reap() async {
    final instanceFile = File(p.join(dataDir, instanceFileName));
    Map<String, dynamic>? record;
    try {
      if (!await instanceFile.exists()) {
        return null;
      }
      final decoded = jsonDecode(await instanceFile.readAsString());
      if (decoded is Map<String, dynamic>) {
        record = decoded;
      }
    } catch (error) {
      // 文件损坏时按“没有遗留进程”处理，不能因此阻止应用启动。
      onNote?.call('读取后端实例信息失败，跳过遗留进程清理：$error');
    }

    if (record != null) {
      final port = (record['port'] as num?)?.toInt();
      final key = record['shutdownKey'];
      if (port != null &&
          port > 0 &&
          port < 65536 &&
          key is String &&
          key.isNotEmpty) {
        final status = await _requestShutdown(port, key);
        // 只有旧实例真的认这个关闭密钥（200）时才等它退出。
        // 返回 404/403 说明端口上已经不是我们的后端，记录过期，可以继续。
        if (status == 200 && !await _waitForPortRelease(port)) {
          // 两个后端同时写同一个 SQLite 会出现写入失败和数据不一致，
          // 宁可让用户看到明确错误，也不能悄悄换端口再起一个。
          return '上一次的后端进程没有在 5 秒内退出（端口 $port 仍被占用）。'
              '为避免两个进程同时写同一个数据库，本次启动已停止。'
              '请关闭残留的 javaw 进程后重新打开 Atsume。';
        }
      }
    }

    try {
      await instanceFile.delete();
    } on FileSystemException catch (error) {
      onNote?.call('删除后端实例信息失败：$error');
    }
    return null;
  }

  /// 请遗留后端通过关闭密钥自行退出；返回 HTTP 状态码，连接失败返回 -1。
  Future<int> _requestShutdown(int port, String shutdownKey) {
    final client = HttpClient()
      ..connectionTimeout = const Duration(milliseconds: 500);
    Future<int> request() async {
      try {
        final request = await client
            .postUrl(
              Uri(
                scheme: 'http',
                host: '127.0.0.1',
                port: port,
                path: '/api/system/shutdown',
              ),
            )
            .timeout(const Duration(seconds: 1));
        request.headers.set(shutdownKeyHeader, shutdownKey);
        final response = await request.close().timeout(
          const Duration(seconds: 2),
        );
        await response.drain<void>();
        onNote?.call('已请求遗留后端退出（端口 $port，HTTP ${response.statusCode}）');
        return response.statusCode;
      } catch (error) {
        onNote?.call('没有可关闭的遗留后端（端口 $port）：$error');
        return -1;
      }
    }

    return request().whenComplete(() => client.close(force: true));
  }

  /// 等待遗留进程释放端口；关闭流程需要时间释放 SQLite 连接和 Tomcat。
  Future<bool> _waitForPortRelease(int port) async {
    final deadline = DateTime.now().add(releaseTimeout);
    while (DateTime.now().isBefore(deadline)) {
      if (!await _isListening(port)) {
        return true;
      }
      await Future<void>.delayed(const Duration(milliseconds: 100));
    }
    return !await _isListening(port);
  }

  Future<bool> _isListening(int port) async {
    Socket? socket;
    try {
      socket = await Socket.connect(
        InternetAddress.loopbackIPv4,
        port,
        timeout: const Duration(milliseconds: 80),
      );
      return true;
    } on SocketException {
      return false;
    } on TimeoutException {
      return false;
    } finally {
      await socket?.close();
    }
  }
}
