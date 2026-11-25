import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:path/path.dart' as p;

import '../logging/app_logger.dart';
import 'backend_exception.dart';
import 'backend_paths.dart';

/// 负责启动、探测与停止本地 Spring Boot 进程。
///
/// 与旧 Tauri 外壳保持同样的启动参数和数据目录约定；
/// 退出时由 UI 层主动调用 [stop]，这里不注册进程级钩子。
class BackendService {
  BackendService({
    required this.paths,
    this.networkEnvironment = const <String, String>{},
  });

  final BackendPaths paths;

  /// 由用户设置转换出的代理与镜像环境变量，交给 Spring 的配置绑定。
  final Map<String, String> networkEnvironment;

  Process? _process;
  IOSink? _logSink;
  final List<String> _tail = <String>[];
  int? _exitCode;
  bool _stopping = false;
  bool _ready = false;
  int? _activePort;
  final StreamController<int> _exitController = StreamController<int>.broadcast();

  bool get isReady => _ready;
  bool get ownsProcess => _process != null;

  /// 运行期异常退出的通知。启动阶段由 [waitUntilReady] 轮询，就绪后靠这个流。
  Stream<int> get exits => _exitController.stream;

  /// 最近的后端输出，用于崩溃后给用户可复制的诊断信息。
  String get lastOutput => _tail.join('\n');

  /// 实际使用的回环端口。端口被占用时会换成系统分配的空闲端口。
  int get port => _activePort ?? paths.port;

  /// 启动后端。
  ///
  /// 返回 true 表示端口上已经有一个可用的 NexusSearch 服务，本次直接复用，
  /// 不创建新进程（热重启时很常见）。
  Future<bool> launch() async {
    if (_process != null) {
      return false;
    }
    _exitCode = null;
    _stopping = false;
    _activePort = paths.port;
    final setupClock = Stopwatch()..start();
    await _prepareDirectories();
    await _openLog();
    final setupMs = setupClock.elapsedMilliseconds;

    final probeClock = Stopwatch()..start();
    final reusedService = await _probe();
    final probeMs = probeClock.elapsedMilliseconds;
    if (reusedService) {
      _writeLogNote('检测到端口 $port 上已有可用服务，直接复用');
      AppLogger.instance.info(
        '后端启动准备：目录与日志 ${setupMs}ms，端口探测 ${probeMs}ms，复用已有服务',
      );
      _ready = true;
      return true;
    }

    final portClock = Stopwatch()..start();
    _activePort = await _selectAvailablePort();
    final portMs = portClock.elapsedMilliseconds;
    if (port != paths.port) {
      _writeLogNote('端口 ${paths.port} 被占用，改用 $port');
    }
    AppLogger.instance.info(
      '后端启动准备：目录与日志 ${setupMs}ms，端口探测 ${probeMs}ms，端口选择 ${portMs}ms',
    );

    if (p.isAbsolute(paths.javaPath) && !File(paths.javaPath).existsSync()) {
      final error = BackendException(
        '找不到 Java 运行时',
        detail:
            '期望路径：${paths.javaPath}\n'
            '请安装 JRE 17 并设置 JAVA_HOME，或用 NEXUS_JAVA 指向 javaw.exe。',
      );
      AppLogger.instance.error('启动失败：${error.message}', error: error.detail);
      throw error;
    }

    if (!File(paths.jarPath).existsSync()) {
      final error = BackendException(
        '找不到后端程序',
        detail:
            '期望路径：${paths.jarPath}\n'
            '开发环境请先在项目根目录运行 mvn -DskipTests package 生成 target/nexus-search.jar，'
            '或用 NEXUS_BACKEND_JAR 指向已有的 jar。',
      );
      AppLogger.instance.error('启动失败：${error.message}', error: error.detail);
      throw error;
    }

    final arguments = _buildArguments();
    _writeLogNote('启动命令：${paths.javaPath} ${arguments.join(' ')}');
    AppLogger.instance.info(
      '启动后端：java=${paths.javaPath} jar=${paths.jarPath} port=$port',
    );

    Process process;
    try {
      process = await Process.start(
        paths.javaPath,
        arguments,
        workingDirectory: paths.dataDir,
        environment: <String, String>{
          'NEXUS_DESKTOP': '1',
          'NEXUS_DATA_DIR': paths.dataDir,
          'UPLOAD_DIR': paths.uploadDir,
          // 人机验证的浏览器 profile 也放在数据目录里，避免写用户主目录。
          'HOME': paths.browserProfileDir,
          'TEMP': paths.tempDir,
          'TMP': paths.tempDir,
          ...networkEnvironment,
        },
      );
    } on ProcessException catch (error) {
      AppLogger.instance.error('无法启动 Java 进程', error: error);
      throw BackendException(
        '无法启动 Java 进程',
        detail: '${error.message}\nJava 路径：${paths.javaPath}',
      );
    }

    _process = process;
    _writeLogNote('后端进程已创建，pid=${process.pid}');
    _pump(process.stdout);
    _pump(process.stderr);
    unawaited(process.exitCode.then(_onProcessExit));

    return false;
  }

  /// 轮询接口直到后端真正可用。
  ///
  /// 只探测端口不够：Tomcat 开始监听时数据库迁移可能还没跑完。
  /// `/api/system/ready` 会走一次数据库查询，能同时验证 Web 层和 SQLite。
  Future<void> waitUntilReady({
    Duration timeout = const Duration(seconds: 90),
    void Function(Duration elapsed)? onTick,
  }) async {
    final startedAt = DateTime.now();
    while (true) {
      final elapsed = DateTime.now().difference(startedAt);

      if (_exitCode != null) {
        throw BackendException(
          '本地服务启动后立即退出（代码 $_exitCode）',
          detail: _tail.isEmpty
              ? '后端没有输出日志，请查看 ${paths.logPath}'
              : _tail.join('\n'),
        );
      }

      if (await _probe()) {
        _ready = true;
        AppLogger.instance.info(
          '后端就绪，耗时 ${elapsed.inMilliseconds}ms，端口 $port',
        );
        return;
      }

      if (elapsed >= timeout) {
        throw BackendException(
          '本地服务启动超时（${timeout.inSeconds} 秒）',
          detail: _tail.isEmpty
              ? '后端没有输出日志，请查看 ${paths.logPath}'
              : _tail.join('\n'),
        );
      }

      onTick?.call(elapsed);
      await Future<void>.delayed(const Duration(milliseconds: 150));
    }
  }

  /// 停止由本进程启动的后端；复用的外部进程不受影响。
  Future<void> stop() async {
    _stopping = true;
    final process = _process;
    _process = null;
    _ready = false;

    if (process != null) {
      _writeLogNote('正在停止本地服务，pid=${process.pid}');
      process.kill();
      try {
        await process.exitCode.timeout(const Duration(seconds: 5));
      } on TimeoutException {
        // Windows 上 kill 已经是 TerminateProcess；这里只是兜底。
        process.kill(ProcessSignal.sigkill);
      }
    }

    await _closeLog();
  }

  Future<void> dispose() async {
    await stop();
    await _exitController.close();
  }

  Future<void> _prepareDirectories() async {
    try {
      await Directory(paths.dataDir).create(recursive: true);
      await Directory(paths.tempDir).create(recursive: true);
      await Directory(p.dirname(paths.logPath)).create(recursive: true);
    } on FileSystemException catch (error) {
      // Flutter 的 data 目录与 exe 同级，权限问题必须说清楚写到哪、怎么改。
      throw BackendException(
        '无法创建数据目录',
        detail:
            '${error.path ?? paths.dataDir}\n${error.message}（errno=${error.osError?.errorCode}）\n'
            '请确认该目录可写，或用 NEXUS_DATA_DIR 指向其它可写目录。',
      );
    }
  }

  Future<int> _selectAvailablePort() async {
    if (await _canBind(paths.port)) {
      return paths.port;
    }
    // 固定端口被其它程序占用时不能直接拒绝启动：用户往往不知道是谁占了它。
    // 交给系统分配一个空闲回环端口，再通过 --server.port 传给 Spring。
    final socket = await ServerSocket.bind(InternetAddress.loopbackIPv4, 0);
    final selected = socket.port;
    await socket.close();
    return selected;
  }

  Future<bool> _canBind(int candidate) async {
    ServerSocket? socket;
    try {
      socket = await ServerSocket.bind(
        InternetAddress.loopbackIPv4,
        candidate,
      );
      return true;
    } on SocketException {
      return false;
    } finally {
      await socket?.close();
    }
  }

  Future<bool> _probe() async {
    // 端口没人监听时不必发 HTTP：Windows 上连接被拒也会等满连接超时，
    // 实测每次冷启动因此白等约 1 秒；短超时 TCP 探测能立刻返回。
    if (!await _isListening(port)) {
      return false;
    }
    final client = HttpClient()..connectionTimeout = const Duration(seconds: 1);
    try {
      final request = await client
          .getUrl(Uri.parse('http://127.0.0.1:$port/api/system/ready'))
          .timeout(const Duration(seconds: 2));
      request.headers.set(HttpHeaders.acceptHeader, 'application/json');
      final response = await request.close().timeout(
        const Duration(seconds: 2),
      );
      await response.drain<void>();
      return response.statusCode == HttpStatus.ok;
    } catch (_) {
      // 启动阶段连接被拒绝是正常情况，用它来判断“还没起来”，不向上抛。
      return false;
    } finally {
      client.close(force: true);
    }
  }

  /// 只判断回环端口有没有人监听，不发送业务请求。
  Future<bool> _isListening(int candidate) async {
    Socket? socket;
    try {
      socket = await Socket.connect(
        InternetAddress.loopbackIPv4,
        candidate,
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

  List<String> _buildArguments() {
    final arguments = <String>[
      // 单用户桌面应用，SerialGC 比 G1 少一组 GC 线程，实测工作集更小。
      '-XX:+UseSerialGC',
      // 后端是本地常驻的小服务，C2 分层编译的启动代价远大于收益：
      // 实测冷启动从约 5.9 秒降到 3.6 秒，搜索本身仍以网络等待为主。
      '-XX:TieredStopAtLevel=1',
      '-Xms64m',
      '-Xmx160m',
      '-XX:MaxMetaspaceSize=128m',
      // Bangumi 等站点在国内网络需要走系统代理。
      '-Djava.net.useSystemProxies=true',
      '-Dfile.encoding=UTF-8',
      '-Djava.io.tmpdir=${paths.tempDir}',
    ];

    // 排查内存或 GC 问题时可以追加参数，同名参数以后出现的为准。
    final extra = Platform.environment['NEXUS_JAVA_OPTS'];
    if (extra != null && extra.trim().isNotEmpty) {
      arguments.addAll(extra.trim().split(RegExp(r'\s+')));
    }

    arguments.addAll(<String>[
      '-jar',
      paths.jarPath,
      '--server.port=$port',
      '--spring.profiles.active=desktop',
    ]);
    return arguments;
  }

  void _pump(Stream<List<int>> stream) {
    stream
        .transform(utf8.decoder)
        .transform(const LineSplitter())
        .listen(
          (line) {
            _writeLog(line);
            _tail.add(line);
            if (_tail.length > 120) {
              _tail.removeAt(0);
            }
          },
          onError: (Object error) {
            _writeLogNote('读取后端日志失败：$error');
          },
        );
  }

  void _onProcessExit(int code) {
    _exitCode = code;
    _ready = false;
    // 进程已经退出，必须释放引用，否则“重试”会误以为进程还在。
    _process = null;
    if (_stopping) {
      _writeLogNote('本地服务已停止（代码 $code）');
    } else {
      // 运行期退出必须留下可检索的错误，方便用户反馈“用着用着就断了”。
      _writeLogNote('本地服务意外退出（代码 $code）', level: AppLogLevel.error);
      if (!_exitController.isClosed) {
        _exitController.add(code);
      }
    }
  }

  void _writeLog(String line) {
    try {
      _logSink?.writeln(line);
    } catch (_) {
      // 日志写失败不能反过来影响启动流程。
    }
  }

  void _writeLogNote(String note, {AppLogLevel level = AppLogLevel.info}) {
    _writeLog('[nexus-shell] $note');
    switch (level) {
      case AppLogLevel.debug:
        AppLogger.instance.debug('[后端] $note');
      case AppLogLevel.info:
        AppLogger.instance.info('[后端] $note');
      case AppLogLevel.warn:
        AppLogger.instance.warn('[后端] $note');
      case AppLogLevel.error:
        AppLogger.instance.error('[后端] $note');
    }
  }

  Future<void> _closeLog() async {
    final sink = _logSink;
    _logSink = null;
    if (sink == null) {
      return;
    }
    try {
      await sink.flush();
      await sink.close();
    } catch (_) {
      // 进程已经退出时关闭日志可能失败，忽略即可。
    }
  }

  /// 打开本次启动的日志文件；重复重试时不重复打开。
  Future<void> _openLog() async {
    if (_logSink != null) {
      return;
    }
    final file = File(paths.logPath);
    await _rotateBackendLog(file);
    _logSink = file.openWrite(mode: FileMode.append);
    _writeLogNote('---- ${DateTime.now().toIso8601String()} ----');
  }

  /// 后端 stdout 日志同样需要轮转，否则长期运行会无限增长。
  Future<void> _rotateBackendLog(File file) async {
    try {
      if (!await file.exists() || await file.length() < 8 * 1024 * 1024) {
        return;
      }
      final older = File('${file.path}.1');
      if (await older.exists()) {
        await older.delete();
      }
      await file.rename(older.path);
    } catch (error) {
      // 轮转失败不能阻止后端启动，继续追加到原文件即可。
      AppLogger.instance.warn('后端日志轮转失败', error: error);
    }
  }
}
