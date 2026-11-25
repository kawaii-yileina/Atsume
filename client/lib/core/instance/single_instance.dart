import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:path/path.dart' as p;

import '../logging/app_logger.dart';

/// 单实例守卫。
///
/// 为什么不用文件锁：
/// Windows 上 `RandomAccessFile.lock` 在部分场景下对跨进程并不生效，实测两个
/// 客户端都能拿到“所有权”。这里改成绑定固定回环端口的控制通道：
/// 端口只有一个进程能绑定，第二个进程连上去发送 `activate` 后退出。
///
/// 机制：
/// 1. 依次尝试绑定 17891~17900；第一个成功的进程成为主实例；
/// 2. 主实例把控制端口写入 `runtime.json`，并监听激活请求；
/// 3. 后启动的进程读 `runtime.json` 并连接；连不上说明是崩溃残留，忽略后重新绑定；
/// 4. 两个实例几乎同时启动时，写完后各等 200ms 再读一次运行文件，只保留最后写入者。
class SingleInstanceGuard {
  SingleInstanceGuard._(this.dataDir, this._server);

  static const int firstControlPort = 17891;

  static const int maxControlPorts = 10;

  final String dataDir;
  final ServerSocket _server;
  bool _disposed = false;

  String get runtimePath => p.join(dataDir, 'runtime.json');

  int get controlPort => _server.port;

  /// 尝试成为唯一实例；返回 null 表示已有实例在运行，调用方应直接退出。
  static Future<SingleInstanceGuard?> acquire({
    required String dataDir,
    required Future<void> Function() onActivate,
  }) async {
    await Directory(dataDir).create(recursive: true);

    // 快速路径：已有实例能响应，直接退出。
    if (await _signalExisting(dataDir)) {
      AppLogger.instance.info('检测到已有实例，已请求聚焦现有窗口');
      return null;
    }

    ServerSocket? server;
    for (var offset = 0; offset < maxControlPorts; offset++) {
      try {
        server = await ServerSocket.bind(
          InternetAddress.loopbackIPv4,
          firstControlPort + offset,
        );
        break;
      } on SocketException {
        // 该端口被占用，继续尝试下一个。
      }
    }
    // 全部端口被无关程序占用时仍然要能启动；随机端口只影响并发启动的仲裁。
    server ??= await ServerSocket.bind(InternetAddress.loopbackIPv4, 0);

    final guard = SingleInstanceGuard._(dataDir, server);
    await guard._writeRuntime();
    server.listen(
      (socket) => guard._handleConnection(socket, onActivate),
      onError: (Object error) {
        AppLogger.instance.warn('单实例控制端口异常', error: error);
      },
    );

    // 同时启动时后写入者获胜：等一小段时间再读，发现别人写了运行文件就让位。
    await Future<void>.delayed(const Duration(milliseconds: 200));
    final runtime = await _readRuntime(File(guard.runtimePath));
    final ownerPort = runtime?['controlPort'];
    if (ownerPort is num && ownerPort.toInt() != guard.controlPort) {
      if (await _signalExisting(dataDir)) {
        AppLogger.instance.info('另一个实例已先启动，当前进程退出');
        await guard.dispose();
        return null;
      }
    }

    AppLogger.instance.info('已获得单实例控制端口 ${guard.controlPort}');
    return guard;
  }

  void _handleConnection(
    Socket socket,
    Future<void> Function() onActivate,
  ) async {
    try {
      final command = await socket
          .cast<List<int>>()
          .transform(utf8.decoder)
          .transform(const LineSplitter())
          .first
          .timeout(const Duration(seconds: 2));
      if (command.trim() == 'activate') {
        unawaited(onActivate());
      }
      socket.writeln('ok');
      await socket.flush();
    } catch (error) {
      // 控制连接失败不影响主窗口，最多是这次没有聚焦成功。
      AppLogger.instance.debug('处理单实例激活请求失败', error: error);
    } finally {
      await socket.close();
    }
  }

  Future<void> _writeRuntime() async {
    final file = File(runtimePath);
    await file.parent.create(recursive: true);
    await file.writeAsString(
      jsonEncode(<String, Object?>{
        'pid': pid,
        'controlPort': _server.port,
        'startedAt': DateTime.now().toIso8601String(),
      }),
      flush: true,
    );
  }

  Future<void> dispose() async {
    if (_disposed) {
      return;
    }
    _disposed = true;
    await _server.close();
    try {
      final runtime = File(runtimePath);
      if (await runtime.exists()) {
        final payload = await _readRuntime(runtime);
        // 只删除自己写的那份，避免把后继实例的运行文件删掉。
        if (payload?['controlPort'] == _server.port) {
          await runtime.delete();
        }
      }
    } catch (error) {
      AppLogger.instance.debug('删除单实例运行文件失败', error: error);
    }
  }

  /// 通知已在运行的实例。只有运行文件已经存在时才重试连接，
  /// 避免冷启动时白白等待 1 秒多。
  static Future<bool> _signalExisting(String dataDir) async {
    final runtimeFile = File(p.join(dataDir, 'runtime.json'));
    var sawRuntime = false;
    // 端口绑定后到 listen 生效之间只有毫秒级空窗，两次重试足够；
    // 之前重试到 5 秒以上，进程被强杀留下运行文件时会让下次启动莫名变慢。
    for (var attempt = 0; attempt < 2; attempt++) {
      final runtime = await _readRuntime(runtimeFile);
      if (runtime == null) {
        if (!sawRuntime) {
          return false;
        }
        await Future<void>.delayed(const Duration(milliseconds: 80));
        continue;
      }
      sawRuntime = true;
      final controlPort = runtime['controlPort'];
      final startedAt = DateTime.tryParse(
        runtime['startedAt'] as String? ?? '',
      );
      // 只有刚写入的运行文件才值得等待；几小时前的残留连不上就是崩溃残留。
      final fresh =
          startedAt != null &&
          DateTime.now().difference(startedAt).abs() <
              const Duration(seconds: 20);
      if (controlPort is num && controlPort > 0 && controlPort < 65536) {
        Socket? socket;
        try {
          socket = await Socket.connect(
            InternetAddress.loopbackIPv4,
            controlPort.toInt(),
            timeout: const Duration(milliseconds: 200),
          );
          socket.writeln('activate');
          await socket.flush();
          return true;
        } catch (_) {
          // 实例可能正在退出；只有新实例才继续重试。
          if (!fresh) {
            return false;
          }
        } finally {
          await socket?.close();
        }
      } else if (!fresh) {
        return false;
      }
      await Future<void>.delayed(const Duration(milliseconds: 80));
    }
    return false;
  }

  static Future<Map<String, dynamic>?> _readRuntime(File file) async {
    try {
      if (!await file.exists()) {
        return null;
      }
      final decoded = jsonDecode(await file.readAsString());
      return decoded is Map<String, dynamic> ? decoded : null;
    } catch (_) {
      return null;
    }
  }
}
