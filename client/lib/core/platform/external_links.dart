import 'dart:io';

import 'package:path/path.dart' as p;

/// 用系统浏览器打开外部链接。
///
/// 小说和漫画暂时没有内置阅读器，章节点击后交给系统浏览器处理；
/// 这里只接受 http/https，避免把任意本地路径交给 shell。
Future<bool> openExternalUrl(String url) async {
  final uri = Uri.tryParse(url.trim());
  if (uri == null || (uri.scheme != 'http' && uri.scheme != 'https')) {
    return false;
  }
  if (!Platform.isWindows) {
    return false;
  }
  // explorer 运行在用户正常权限下，由它转交 URL，可以避开应用以管理员权限启动时
  // Edge/Chrome 弹出的“以提升的权限运行”提示。rundll32 只作为兜底。
  try {
    await Process.start('explorer.exe', <String>[
      uri.toString(),
    ], mode: ProcessStartMode.detached);
    return true;
  } on ProcessException {
    // 继续尝试系统协议处理器。
  }
  try {
    await Process.start('rundll32.exe', <String>[
      'url.dll,FileProtocolHandler',
      uri.toString(),
    ], mode: ProcessStartMode.detached);
    return true;
  } on ProcessException {
    return false;
  }
}

/// 在资源管理器中打开本地目录（下载目录、图集子目录）。
///
/// 只接受绝对路径，避免把相对路径解析到应用工作目录；
/// 目录不存在时返回 false，由调用方提示用户。
Future<bool> openDirectory(String path) async {
  final trimmed = path.trim();
  if (trimmed.isEmpty || !Platform.isWindows) {
    return false;
  }
  // 相对路径会按进程工作目录解析，可能打开源码目录或系统目录；
  // 这里只接受绝对路径，和注释承诺保持一致。
  if (!p.isAbsolute(trimmed)) {
    return false;
  }
  final directory = Directory(trimmed);
  if (!await directory.exists()) {
    return false;
  }
  try {
    await Process.start('explorer.exe', <String>[
      directory.absolute.path,
    ], mode: ProcessStartMode.detached);
    return true;
  } on ProcessException {
    return false;
  }
}
