import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/logging/app_logger.dart';
import 'package:nexus_desktop/core/logging/diagnostic_bundle.dart';
import 'package:path/path.dart' as p;

/// 诊断报告要能直接发给维护者，且不能带出凭据。
void main() {
  late Directory root;

  setUp(() {
    root = Directory(
      p.join(
        Directory.current.path,
        '.dart_tool',
        'test-tmp',
        'diagnostic_${DateTime.now().microsecondsSinceEpoch}',
      ),
    );
  });

  tearDown(() {
    if (root.existsSync()) {
      root.deleteSync(recursive: true);
    }
  });

  test('报告包含前后端日志，并统一脱敏', () async {
    final logger = AppLogger.instance;
    logger.init(logDirectory: p.join(root.path, 'logs'));
    logger.info('Authorization: Bearer client-secret');
    logger.warn('搜索失败');
    await logger.flush();

    final backendLog = File(p.join(root.path, 'logs', 'backend.log'));
    await backendLog.writeAsString('Cookie: SESSION=backend-secret\n后端已启动');

    final report = await buildDiagnosticReport(dataDir: root.path);

    expect(report, contains('客户端日志'));
    expect(report, contains('后端进程日志'));
    expect(report, contains('后端已启动'));
    expect(report, isNot(contains('client-secret')));
    expect(report, isNot(contains('backend-secret')));
    expect(report, contains('搜索失败'));
  });
}
