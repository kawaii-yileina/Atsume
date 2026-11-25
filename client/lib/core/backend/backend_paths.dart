import 'dart:io';

import 'package:path/path.dart' as p;

/// 本地后端的路径与端口约定。
///
/// 顺序与旧 Tauri 外壳保持一致，方便直接用现有构建产物启动：
/// 数据目录取 `NEXUS_DATA_DIR`，jar 取打包目录或仓库 `target/`。
class BackendPaths {
  const BackendPaths({
    required this.dataDir,
    required this.jarPath,
    required this.javaPath,
    required this.port,
  });

  final String dataDir;
  final String jarPath;
  final String javaPath;
  final int port;

  static const int defaultPort = 17890;

  String get tempDir => p.join(dataDir, 'tmp');
  String get logPath => p.join(dataDir, 'logs', 'backend.log');
  String get uploadDir => p.join(dataDir, 'uploads');
  String get browserProfileDir => p.join(dataDir, 'browser-profiles');

  /// 解析本次启动要用的路径。
  ///
  /// 只做文件存在性检查，不创建目录；目录由 [BackendService] 在启动前创建。
  static BackendPaths resolve({
    Map<String, String>? environment,
    String? executablePath,
    String? workingDirectory,
  }) {
    final env = environment ?? Platform.environment;
    final exe = executablePath ?? Platform.resolvedExecutable;
    final exeDir = p.dirname(exe);
    final cwd = workingDirectory ?? Directory.current.path;

    final configuredDataDir = _nonEmpty(env['NEXUS_DATA_DIR']);
    final dataDir = configuredDataDir == null
        ? p.join(exeDir, 'nexus-data')
        : p.normalize(p.absolute(configuredDataDir));

    final configuredPort = int.tryParse(env['NEXUS_BACKEND_PORT'] ?? '');
    final port =
        (configuredPort != null && configuredPort > 0 && configuredPort < 65536)
        ? configuredPort
        : defaultPort;

    final jars = jarCandidates(
      exeDir: exeDir,
      workingDirectory: cwd,
      override: _nonEmpty(env['NEXUS_BACKEND_JAR']),
    );
    final javas = javaCandidates(
      exeDir: exeDir,
      environment: env,
      override: _nonEmpty(env['NEXUS_JAVA']),
    );

    return BackendPaths(
      dataDir: dataDir,
      // 找不到时保留第一个候选，报错信息里能指出期望位置。
      jarPath: _firstExistingFile(jars) ?? jars.first,
      javaPath: _firstExistingFile(javas) ?? javas.last,
      port: port,
    );
  }

  /// jar 的查找顺序，先打包布局，再开发布局。
  static List<String> jarCandidates({
    required String exeDir,
    required String workingDirectory,
    String? override,
  }) {
    final candidates = <String>[];
    if (override != null && override.isNotEmpty) {
      candidates.add(override);
    }
    candidates.add(p.join(exeDir, 'backend', 'nexus-search.jar'));

    // 开发时 exe 在 build\windows\x64\runner\Debug 下，
    // 逐级向上找仓库根的 target，最多 7 层足够覆盖不同构建配置。
    var dir = exeDir;
    for (var depth = 0; depth < 7; depth++) {
      candidates.add(p.join(dir, 'target', 'nexus-search.jar'));
      final parent = p.dirname(dir);
      if (parent == dir) {
        break;
      }
      dir = parent;
    }

    candidates.add(p.join(workingDirectory, 'target', 'nexus-search.jar'));
    candidates.add(
      p.join(workingDirectory, '..', 'target', 'nexus-search.jar'),
    );
    return _dedupe(candidates);
  }

  /// javaw 的查找顺序：随包运行时 → JAVA_HOME → PATH。
  static List<String> javaCandidates({
    required String exeDir,
    required Map<String, String> environment,
    String? override,
  }) {
    final candidates = <String>[];
    if (override != null && override.isNotEmpty) {
      candidates.add(override);
    }
    candidates.add(p.join(exeDir, 'runtime', 'bin', 'javaw.exe'));

    final javaHome = _nonEmpty(environment['JAVA_HOME']);
    if (javaHome != null) {
      candidates.add(p.join(javaHome, 'bin', 'javaw.exe'));
    }

    for (final entry in (environment['PATH'] ?? '').split(';')) {
      final dir = entry.trim().replaceAll('"', '');
      if (dir.isEmpty) {
        continue;
      }
      candidates.add(p.join(dir, 'javaw.exe'));
    }

    // 最后的退路：交给 CreateProcess 从 PATH 里找。
    candidates.add('javaw.exe');
    return _dedupe(candidates);
  }

  static String? _firstExistingFile(List<String> candidates) {
    for (final candidate in candidates) {
      if (!p.isAbsolute(candidate)) {
        continue;
      }
      if (File(candidate).existsSync()) {
        return candidate;
      }
    }
    return null;
  }

  static List<String> _dedupe(List<String> values) {
    final seen = <String>{};
    final result = <String>[];
    for (final value in values) {
      if (seen.add(value.toLowerCase())) {
        result.add(value);
      }
    }
    return result;
  }

  static String? _nonEmpty(String? value) {
    final trimmed = value?.trim();
    return (trimmed == null || trimmed.isEmpty) ? null : trimmed;
  }
}
