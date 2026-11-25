import 'dart:async';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:path/path.dart' as p;

import 'log_redaction.dart';

/// 日志级别。和 Kazumi 一样按等级输出，但文件里只保留排查真正需要的内容。
enum AppLogLevel {
  debug('DEBUG'),
  info('INFO '),
  warn('WARN '),
  error('ERROR');

  const AppLogLevel(this.label);

  final String label;
}

/// 客户端日志：追加写入 `nexus-data/logs/client.log`，超过上限后轮转。
///
/// 设计取舍：
/// - 不引入额外日志依赖，避免为几十行写入增加体积和维护面；
/// - 写入串行排队，页面卡顿时也不会出现半行日志；
/// - 先脱敏再落盘，用户导出日志时不会带出 Cookie、Token；
/// - release 不写 debug，避免无意义的文件膨胀。
class AppLogger {
  AppLogger({this.maxBytes = 4 * 1024 * 1024});

  /// 全局实例。测试可以自建实例指向临时目录。
  static final AppLogger instance = AppLogger();

  /// 单个日志文件上限。桌面端排查问题通常只需要最近几百 KB。
  /// 测试可以传更小的值来验证轮转逻辑。
  final int maxBytes;

  /// 保留当前文件和一个历史文件。
  static const int keepFiles = 2;

  static const String fileName = 'client.log';

  String? _logDirectory;
  Future<void> _writeChain = Future<void>.value();
  bool _reportedWriteFailure = false;

  String? get logDirectory => _logDirectory;

  String? get logFilePath {
    final directory = _logDirectory;
    return directory == null ? null : p.join(directory, fileName);
  }

  bool get isInitialized => _logDirectory != null;

  /// 初始化日志目录。必须在任何业务日志之前调用。
  void init({required String logDirectory}) {
    _logDirectory = logDirectory;
    _writeChain = _writeChain.then((_) async {
      try {
        await Directory(logDirectory).create(recursive: true);
        await _rotateIfNeeded(logDirectory);
      } catch (error) {
        _reportWriteFailure(error);
      }
    });
  }

  void debug(Object? message, {Object? error, StackTrace? stackTrace}) {
    _write(AppLogLevel.debug, message, error: error, stackTrace: stackTrace);
  }

  void info(Object? message, {Object? error, StackTrace? stackTrace}) {
    _write(AppLogLevel.info, message, error: error, stackTrace: stackTrace);
  }

  void warn(Object? message, {Object? error, StackTrace? stackTrace}) {
    _write(AppLogLevel.warn, message, error: error, stackTrace: stackTrace);
  }

  void error(Object? message, {Object? error, StackTrace? stackTrace}) {
    _write(AppLogLevel.error, message, error: error, stackTrace: stackTrace);
  }

  /// 等待已排队的日志全部落盘。退出前或导出诊断包前调用。
  Future<void> flush() async {
    try {
      await _writeChain;
    } catch (_) {
      // flush 不应该反过来打断退出流程。
    }
  }

  /// 读取最后 [maxLines] 行，供设置里的日志页展示。
  Future<String> readTail({int maxLines = 300}) async {
    await flush();
    final path = logFilePath;
    if (path == null) {
      return '';
    }
    final file = File(path);
    if (!await file.exists()) {
      return '';
    }
    final content = await file.readAsString();
    if (content.isEmpty) {
      return '';
    }
    final lines = content.split('\n');
    // 文件以换行结尾时会多出一个空串，展示前去掉，避免末尾空白行。
    if (lines.isNotEmpty && lines.last.isEmpty) {
      lines.removeLast();
    }
    final start = lines.length <= maxLines ? 0 : lines.length - maxLines;
    return lines.sublist(start).join('\n');
  }

  /// 清空当前日志文件，保留历史文件。
  Future<void> clear() async {
    final directory = _logDirectory;
    if (directory == null) {
      return;
    }
    _writeChain = _writeChain.then((_) async {
      try {
        final file = File(p.join(directory, fileName));
        if (await file.exists()) {
          await file.writeAsString('');
        }
      } catch (error) {
        _reportWriteFailure(error);
      }
    });
    await flush();
  }

  void _write(
    AppLogLevel level,
    Object? message, {
    Object? error,
    StackTrace? stackTrace,
  }) {
    // release 下丢弃 debug，避免文件里堆满开发期细节。
    if (kReleaseMode && level == AppLogLevel.debug) {
      return;
    }
    final line = _format(level, message, error: error, stackTrace: stackTrace);

    if (kDebugMode) {
      debugPrint(line);
    }

    final directory = _logDirectory;
    if (directory == null) {
      return;
    }

    _writeChain = _writeChain.then((_) async {
      try {
        await Directory(directory).create(recursive: true);
        await _rotateIfNeeded(directory);
        await File(
          p.join(directory, fileName),
        ).writeAsString('$line\n', mode: FileMode.writeOnlyAppend);
      } catch (writeError) {
        _reportWriteFailure(writeError);
      }
    });
  }

  String _format(
    AppLogLevel level,
    Object? message, {
    Object? error,
    StackTrace? stackTrace,
  }) {
    final buffer = StringBuffer()
      ..write(_timestamp())
      ..write(' ')
      ..write(level.label)
      ..write(' ')
      ..write(message ?? '');

    if (error != null) {
      buffer
        ..write(' | ')
        ..write(error);
    }
    if (stackTrace != null) {
      buffer.write('\n');
      buffer.write(_shrinkStack(stackTrace));
    }
    return redactSensitive(buffer.toString());
  }

  /// 堆栈只保留前 12 行，文件里不需要整条框架调用链。
  String _shrinkStack(StackTrace stackTrace) {
    final lines = stackTrace
        .toString()
        .split('\n')
        .map((line) => line.trimRight())
        .where((line) => line.trim().isNotEmpty)
        .take(12);
    return lines.join('\n');
  }

  String _timestamp() {
    final now = DateTime.now();
    String two(int value) => value.toString().padLeft(2, '0');
    String three(int value) => value.toString().padLeft(3, '0');
    return '${now.year}-${two(now.month)}-${two(now.day)} '
        '${two(now.hour)}:${two(now.minute)}:${two(now.second)}.'
        '${three(now.millisecond)}';
  }

  Future<void> _rotateIfNeeded(String directory) async {
    final current = File(p.join(directory, fileName));
    if (!await current.exists()) {
      return;
    }
    if (await current.length() < maxBytes) {
      return;
    }

    // 从最旧的历史文件开始删，保证磁盘占用不会随着运行时间无限增长。
    for (var index = keepFiles - 1; index >= 1; index--) {
      final older = File(p.join(directory, '$fileName.$index'));
      if (await older.exists()) {
        await older.delete();
      }
    }
    await current.rename(p.join(directory, '$fileName.1'));
  }

  void _reportWriteFailure(Object error) {
    if (_reportedWriteFailure) {
      return;
    }
    _reportedWriteFailure = true;
    // 日志写失败不能反过来打断业务；在调试输出里留一次提示即可。
    debugPrint('写客户端日志失败：$error');
  }
}
