import 'package:flutter_test/flutter_test.dart';
import 'package:atsume/core/backend/backend_paths.dart';

void main() {
  group('BackendPaths.resolve', () {
    test('优先使用 ATSUME_DATA_DIR', () {
      final paths = BackendPaths.resolve(
        environment: <String, String>{'ATSUME_DATA_DIR': r'D:\atsume-data'},
        executablePath: r'D:\app\atsume.exe',
        workingDirectory: r'D:\app',
      );

      expect(paths.dataDir, r'D:\atsume-data');
      expect(paths.tempDir, r'D:\atsume-data\tmp');
    });

    test('未配置数据目录时放到 %APPDATA%\\Atsume', () {
      final paths = BackendPaths.resolve(
        environment: <String, String>{
          'APPDATA': r'C:\Users\me\AppData\Roaming',
        },
        executablePath: r'D:\app\atsume.exe',
        workingDirectory: r'D:\app',
      );

      expect(paths.dataDir, r'C:\Users\me\AppData\Roaming\Atsume');
      expect(paths.tempDir, r'C:\Users\me\AppData\Roaming\Atsume\tmp');
    });

    test('读不到 APPDATA 时退回程序目录，保证仍能启动', () {
      final paths = BackendPaths.resolve(
        environment: <String, String>{},
        executablePath: r'D:\app\atsume.exe',
        workingDirectory: r'D:\app',
      );

      expect(paths.dataDir, r'D:\app\atsume-data');
    });

    test('端口非法时回退到默认端口', () {
      final paths = BackendPaths.resolve(
        environment: <String, String>{'ATSUME_BACKEND_PORT': '70000'},
        executablePath: r'D:\app\atsume.exe',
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

      expect(candidates.first, r'D:\app\backend\atsume.jar');
      expect(candidates, contains(r'D:\repo\client\target\atsume.jar'));
      expect(candidates, contains(r'D:\repo\client\..\target\atsume.jar'));
    });

    test('显式配置的 ATSUME_BACKEND_JAR 排在最前', () {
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
