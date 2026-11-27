import 'dart:io';

import 'package:path/path.dart' as p;

import 'app_logger.dart';
import 'log_redaction.dart';

/// 生成一份可以直接贴进 Issue 的诊断报告。
///
/// 只带最近若干行日志和运行环境，不打包数据库、浏览器 Profile 或凭据。
/// 报告再次经过脱敏，防止后端日志里出现未处理的 Cookie 或 Token。
Future<String> buildDiagnosticReport({
  required String dataDir,
  int maxLinesPerFile = 200,
}) async {
  // 路径里带 Windows 用户名，报告要贴到公开 Issue，必须先换成占位符。
  final maskedDataDir = maskUserPaths(dataDir);
  final buffer = StringBuffer()
    ..writeln('Atsume 诊断报告')
    ..writeln('生成时间：${DateTime.now().toIso8601String()}')
    ..writeln(
      '系统：${Platform.operatingSystem} ${Platform.operatingSystemVersion}',
    )
    ..writeln('数据目录：$maskedDataDir')
    ..writeln();

  buffer
    ..writeln('===== 客户端日志 =====')
    ..writeln(
      maskUserPaths(
        await _readTail(AppLogger.instance.logFilePath, maxLinesPerFile),
      ),
    )
    ..writeln()
    ..writeln('===== 后端进程日志 =====')
    ..writeln(
      maskUserPaths(
        await _readTail(
          p.join(dataDir, 'logs', 'backend.log'),
          maxLinesPerFile,
        ),
      ),
    );

  return redactSensitive(buffer.toString());
}

/// 把用户主目录替换成 `%USERPROFILE%`，避免诊断报告泄露账号名。
String maskUserPaths(String input) {
  final home = Platform.environment['USERPROFILE'] ??
      Platform.environment['HOME'];
  if (home == null || home.isEmpty) {
    return input;
  }
  return input.replaceAll(RegExp(RegExp.escape(home), caseSensitive: false),
      '%USERPROFILE%');
}

Future<String> _readTail(String? path, int maxLines) async {
  if (path == null) {
    return '（没有配置日志目录）';
  }
  final file = File(path);
  if (!await file.exists()) {
    return '（暂无日志）';
  }
  try {
    final content = await file.readAsString();
    final lines = content.split('\n');
    if (lines.isNotEmpty && lines.last.isEmpty) {
      lines.removeLast();
    }
    final start = lines.length <= maxLines ? 0 : lines.length - maxLines;
    return lines.sublist(start).join('\n');
  } catch (error) {
    return '（读取失败：$error）';
  }
}
