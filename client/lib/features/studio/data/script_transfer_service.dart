import 'dart:convert';
import 'dart:io';

import 'package:file_selector/file_selector.dart';
import 'package:path/path.dart' as p;

/// 一次导入的文件内容。脚本名从 `atsume-script` 元数据里取，取不到时由页面提示。
class ScriptImportFile {
  const ScriptImportFile({
    required this.fileName,
    required this.content,
    required this.scriptName,
  });

  final String fileName;
  final String content;
  final String? scriptName;
}

/// 脚本导入导出失败：把底层文件错误换成用户能看懂的原因。
class ScriptTransferException implements Exception {
  const ScriptTransferException(this.message);

  final String message;

  @override
  String toString() => message;
}

const XTypeGroup _scriptTypeGroup = XTypeGroup(
  label: 'Atsume 脚本',
  extensions: <String>['js'],
);

/// 单个脚本允许导入的上限；脚本是纯文本，超过这个大小通常是选错文件。
const int _maxScriptBytes = 2 * 1024 * 1024;

/// 让用户选择一个或多个 `.js` 脚本，并读出内容。
///
/// 只负责文件和文本，不判断冲突，也不访问后端；冲突提示由页面结合当前源列表决定。
Future<List<ScriptImportFile>> pickScriptFiles() async {
  final files = await openFiles(
    acceptedTypeGroups: const <XTypeGroup>[_scriptTypeGroup],
  );
  final result = <ScriptImportFile>[];
  for (final file in files) {
    final length = await file.length();
    if (length > _maxScriptBytes) {
      throw ScriptTransferException('${file.name} 超过 2MB，可能不是脚本文件。');
    }
    String content;
    try {
      content = await file.readAsString();
    } on FileSystemException catch (error) {
      throw ScriptTransferException('读取 ${file.name} 失败：${error.message}');
    }
    result.add(
      ScriptImportFile(
        fileName: file.name,
        content: content,
        scriptName: parseScriptName(content),
      ),
    );
  }
  return result;
}

/// 选择单个脚本的保存位置；用户取消时返回 null。
Future<String?> pickScriptExportPath(String scriptName) async {
  final location = await getSaveLocation(
    suggestedName: scriptFileName(scriptName),
    acceptedTypeGroups: const <XTypeGroup>[_scriptTypeGroup],
  );
  return location?.path;
}

/// 选择导出全部脚本的目录；用户取消时返回 null。
Future<String?> pickScriptExportDirectory() {
  return getDirectoryPath(confirmButtonText: '导出到这里');
}

/// 把脚本内容写入指定路径，统一使用 UTF-8。
Future<void> writeScriptFile(String path, String content) async {
  try {
    await File(path).writeAsString(content, flush: true);
  } on FileSystemException catch (error) {
    throw ScriptTransferException('写入 $path 失败：${error.message}');
  }
}

/// 导出文件名只保留安全字符，避免脚本名里的斜杠或冒号破坏目录结构。
String scriptFileName(String scriptName) {
  final safe = scriptName
      .replaceAll(RegExp(r'[<>:"/\\|?*\x00-\x1F]'), '_')
      .trim();
  return '${safe.isEmpty ? 'script' : safe}.js';
}

/// 从脚本头部读取 `name`；格式不合法时返回 null。
String? parseScriptName(String content) {
  final match = RegExp(
    r'/\*\s*atsume-script\s*(\{.*?\})\s*\*/',
    dotAll: true,
  ).firstMatch(content);
  if (match == null) {
    return null;
  }
  try {
    final decoded = jsonDecode(match.group(1)!);
    if (decoded is! Map<String, dynamic>) {
      return null;
    }
    final name = decoded['name'];
    if (name is! String || name.trim().isEmpty) {
      return null;
    }
    return name.trim();
  } on FormatException {
    return null;
  }
}

/// 导出全部时给每个脚本生成目标路径；同名不会发生，但保留扩展名判断。
String scriptPathInDirectory(String directory, String scriptName) {
  return p.join(directory, scriptFileName(scriptName));
}
