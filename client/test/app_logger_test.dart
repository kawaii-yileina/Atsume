import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/logging/app_logger.dart';
import 'package:nexus_desktop/core/logging/log_redaction.dart';
import 'package:path/path.dart' as p;

/// 日志脱敏和文件写入是排查问题的基础，单独覆盖。
void main() {
  group('日志脱敏', () {
    test('Authorization 与 Cookie 的值被替换，字段名保留', () {
      final text = redactSensitive(
        'Authorization: Bearer abc123\nCookie: SESSION=deadbeef',
      );

      expect(text, contains('Authorization'));
      expect(text, contains('Cookie'));
      expect(text, isNot(contains('abc123')));
      expect(text, isNot(contains('deadbeef')));
    });

    test('JSON 里的 token 和 apiKey 不会落盘', () {
      final text = redactSensitive(
        '{"token":"secret-value","apiKey":"key-value","page":2}',
      );

      expect(text, isNot(contains('secret-value')));
      expect(text, isNot(contains('key-value')));
      expect(text, contains('"page":2'));
    });

    test('URL 查询参数里的 token 被替换，其它参数保留', () {
      final text = redactSensitive(
        'https://example.test/api?token=abc123&page=2',
      );

      expect(text, isNot(contains('abc123')));
      expect(text, contains('page=2'));
    });

    test('常见 Key 形态被替换', () {
      final text = redactSensitive(
        'sk-abcdefgh12345 ghp_abcdefghijklmnopqrstuvwxyz AIzaabcdefghijklmnopqrstuv',
      );

      expect(text, isNot(contains('sk-abcdefgh12345')));
      expect(text, isNot(contains('ghp_abcdefghijklmnopqrstuvwxyz')));
      expect(text, isNot(contains('AIzaabcdefghijklmnopqrstuv')));
    });

    test('普通日志不会被误伤', () {
      const text = '搜索关键词=进击的巨人，来源=age，耗时=1200ms';
      expect(redactSensitive(text), text);
    });
  });

  group('日志文件', () {
    late Directory root;
    late String logDir;

    setUp(() {
      // 不写系统临时目录：项目规范要求所有测试产物留在仓库内。
      root = Directory(
        p.join(
          Directory.current.path,
          '.dart_tool',
          'test-tmp',
          'app_logger_${DateTime.now().microsecondsSinceEpoch}',
        ),
      );
      logDir = p.join(root.path, 'logs');
    });

    tearDown(() {
      if (root.existsSync()) {
        root.deleteSync(recursive: true);
      }
    });

    test('写入后能按行读取，debug 在测试环境也会落盘', () async {
      final logger = AppLogger();
      logger.init(logDirectory: logDir);

      logger.info('应用启动');
      logger.error('后端退出', error: StateError('连接被重置'));
      await logger.flush();

      final content = await logger.readTail();
      expect(content, contains('INFO'));
      expect(content, contains('应用启动'));
      expect(content, contains('ERROR'));
      expect(content, contains('连接被重置'));
    });

    test('超过上限后轮转，只保留一个历史文件', () async {
      final logger = AppLogger(maxBytes: 120);
      logger.init(logDirectory: logDir);

      for (var index = 0; index < 12; index++) {
        logger.info('第 $index 条日志，用于触发文件轮转');
      }
      await logger.flush();

      final current = File(p.join(logDir, AppLogger.fileName));
      final rotated = File(p.join(logDir, '${AppLogger.fileName}.1'));
      expect(await current.exists(), isTrue);
      expect(await rotated.exists(), isTrue);
      expect(
        await File(p.join(logDir, '${AppLogger.fileName}.2')).exists(),
        isFalse,
      );
    });

    test('清空后不会影响后续写入', () async {
      final logger = AppLogger();
      logger.init(logDirectory: logDir);
      logger.info('清空前');
      await logger.flush();

      await logger.clear();
      expect(await logger.readTail(), isEmpty);

      logger.info('清空后');
      await logger.flush();
      expect(await logger.readTail(), contains('清空后'));
    });
  });
}
