import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/backend/backend_paths.dart';

void main() {
  group('BackendPaths.resolve', () {
    test('优先使用 NEXUS_DATA_DIR', () {
      final paths = BackendPaths.resolve(
        environment: <String, String>{'NEXUS_DATA_DIR': r'D:\nexus-data'},
        executablePath: r'D:\app\nexus_desktop.exe',
        workingDirectory: r'D:\app',
      );

      expect(paths.dataDir, r'D:\nexus-data');
      expect(paths.tempDir, r'D:\nexus-data\tmp');
    });

    test('未配置数据目录时放在程序目录下', () {
      final paths = BackendPaths.resolve(
        environment: <String, String>{},
        executablePath: r'D:\app\nexus_desktop.exe',
        workingDirectory: r'D:\app',
      );

      expect(paths.dataDir, r'D:\app\nexus-data');
    });

    test('端口非法时回退到默认端口', () {
      final paths = BackendPaths.resolve(
        environment: <String, String>{'NEXUS_BACKEND_PORT': '70000'},
        executablePath: r'D:\app\nexus_desktop.exe',
        workingDirectory: r'D:\app',
      );

      expect(paths.port, BackendPaths.defaultPort);
    });
  });

  group('BackendPaths.jarCandidates', () {
    test('打包目录排在仓库 target 之前', () {
      final candidates = BackendPaths.jarCandidates(
        exeDir: r'D:\app',
        workingDirectory: r'D:\repo\client',
      );

      expect(candidates.first, r'D:\app\backend\nexus-search.jar');
      expect(candidates, contains(r'D:\repo\client\target\nexus-search.jar'));
      expect(
        candidates,
        contains(r'D:\repo\client\..\target\nexus-search.jar'),
      );
    });

    test('显式配置的 NEXUS_BACKEND_JAR 排在最前', () {
      final candidates = BackendPaths.jarCandidates(
        exeDir: r'D:\app',
        workingDirectory: r'D:\repo',
        override: r'D:\build\custom.jar',
      );

      expect(candidates.first, r'D:\build\custom.jar');
    });
  });

  group('BackendPaths.javaCandidates', () {
    test('JAVA_HOME 排在 PATH 之前', () {
      final candidates = BackendPaths.javaCandidates(
        exeDir: r'D:\app',
        environment: <String, String>{
          'JAVA_HOME': r'D:\jdk',
          'PATH': r'C:\Windows;D:\tools',
        },
      );

      final javaHome = candidates.indexOf(r'D:\jdk\bin\javaw.exe');
      final fromPath = candidates.indexOf(r'D:\tools\javaw.exe');
      expect(javaHome, greaterThanOrEqualTo(0));
      expect(fromPath, greaterThan(javaHome));
    });
  });
}
