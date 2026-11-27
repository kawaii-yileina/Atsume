import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'package:crypto/crypto.dart';
import 'package:path/path.dart' as p;

import '../backend/backend_paths.dart';
import '../logging/app_logger.dart';

/// 网络图片的本地磁盘缓存。
///
/// 为什么客户端自己做：现有图片有的来自 Bangumi（直连），有的走本地图片代理，
/// 且 Flutter 的 `Image.network` 只有内存缓存，重启或离线后封面就没了。
/// 官方 `cached_network_image` 依赖的 `flutter_cache_manager` 不支持 Windows，
/// 会在 Windows 上缺 SQLite 实现，因此这里只保留"文件 + 容量上限 + 按访问时间淘汰"。
///
/// 约定：
/// - 文件名是 URL 的 SHA-256，避免超长地址和非法字符；
/// - 最后修改时间既表示"最近访问"，也是过期判断依据；
/// - 写入先落临时文件再改名，进程中断不会留下半张图。
class DiskImageCache {
  DiskImageCache({
    required this.rootDir,
    this.maxBytes = _defaultMaxBytes,
    this.maxAge = const Duration(days: 30),
    DateTime Function()? clock,
    void Function(String message, Object? error)? onError,
  }) : _clock = clock ?? DateTime.now,
       _onError = onError ?? _logDebug;

  /// 默认总容量：500MB 左右对几百张封面足够，且不会把用户磁盘吃满。
  static const int _defaultMaxBytes = 512 * 1024 * 1024;

  /// 单张图片上限：超过它的多半是壁纸或异常响应，不缓存以免挤占空间。
  static const int _maxSingleFileBytes = 16 * 1024 * 1024;

  /// 两次全量扫描的间隔；每次写入都扫目录会让首屏变慢。
  static const Duration _pruneInterval = Duration(minutes: 10);

  final String rootDir;

  final int maxBytes;

  final Duration maxAge;

  final DateTime Function() _clock;

  final void Function(String message, Object? error) _onError;

  DateTime? _lastPruneAt;

  /// 读取缓存；未命中、过期或文件损坏时返回 null。
  Future<Uint8List?> read(String url) async {
    if (url.isEmpty) {
      return null;
    }
    final file = File(_pathFor(url));
    try {
      if (!await file.exists()) {
        return null;
      }
      final stat = await file.stat();
      if (_clock().difference(stat.modified) > maxAge) {
        await _deleteQuietly(file);
        return null;
      }
      final bytes = await file.readAsBytes();
      if (bytes.isEmpty) {
        await _deleteQuietly(file);
        return null;
      }
      // 命中即刷新访问时间，淘汰时"最久未看"的图片先走。
      await file.setLastModified(_clock());
      return bytes;
    } on FileSystemException catch (error) {
      _onError('读取图片缓存失败', error);
      return null;
    }
  }

  /// 写入缓存；写失败只影响下次是否还要联网，不影响当前显示。
  Future<void> write(String url, Uint8List bytes) async {
    if (url.isEmpty || bytes.isEmpty || bytes.length > _maxSingleFileBytes) {
      return;
    }
    final file = File(_pathFor(url));
    try {
      await file.parent.create(recursive: true);
      final temp = File('${file.path}.tmp');
      await temp.writeAsBytes(bytes, flush: true);
      if (await file.exists()) {
        await file.delete();
      }
      await temp.rename(file.path);
    } on FileSystemException catch (error) {
      _onError('写入图片缓存失败', error);
      return;
    }
    await _maybePrune();
  }

  /// 清理过期文件，并在超出容量时从最久未访问的开始删除。
  Future<void> prune() async {
    final directory = Directory(rootDir);
    if (!await directory.exists()) {
      return;
    }
    final now = _clock();
    final alive = <File, DateTime>{};
    var totalBytes = 0;
    try {
      await for (final entity in directory.list(
        recursive: true,
        followLinks: false,
      )) {
        if (entity is! File || entity.path.endsWith('.tmp')) {
          continue;
        }
        final stat = await entity.stat();
        if (now.difference(stat.modified) > maxAge) {
          await _deleteQuietly(entity);
          continue;
        }
        totalBytes += stat.size;
        alive[entity] = stat.modified;
      }
      if (totalBytes <= maxBytes) {
        return;
      }
      final ordered = alive.entries.toList()
        ..sort((a, b) => a.value.compareTo(b.value));
      for (final entry in ordered) {
        if (totalBytes <= maxBytes) {
          break;
        }
        final size = await entry.key.length();
        await _deleteQuietly(entry.key);
        totalBytes -= size;
      }
    } on FileSystemException catch (error) {
      _onError('清理图片缓存失败', error);
    }
  }

  /// 当前缓存占用字节数，供设置页显示。
  Future<int> currentBytes() async {
    final directory = Directory(rootDir);
    if (!await directory.exists()) {
      return 0;
    }
    var total = 0;
    try {
      await for (final entity in directory.list(
        recursive: true,
        followLinks: false,
      )) {
        if (entity is File) {
          total += await entity.length();
        }
      }
    } on FileSystemException catch (error) {
      _onError('统计图片缓存大小失败', error);
    }
    return total;
  }

  /// 清空缓存；设置页提供"清理图片缓存"时调用。
  Future<void> clear() async {
    final directory = Directory(rootDir);
    try {
      if (await directory.exists()) {
        await directory.delete(recursive: true);
      }
    } on FileSystemException catch (error) {
      _onError('清空图片缓存失败', error);
    }
  }

  /// URL 对应的缓存文件路径。
  String pathForUrl(String url) => _pathFor(url);

  String _pathFor(String url) {
    final digest = sha256.convert(utf8.encode(url)).toString();
    return p.join(
      rootDir,
      digest.substring(0, 2),
      '$digest${_extensionOf(url)}',
    );
  }

  /// 只用来决定文件后缀；解码由 Flutter 根据内容判断，不依赖后缀。
  String _extensionOf(String url) {
    final path = Uri.tryParse(url)?.path.toLowerCase() ?? '';
    for (final extension in const <String>[
      '.jpg',
      '.jpeg',
      '.png',
      '.webp',
      '.gif',
      '.avif',
    ]) {
      if (path.endsWith(extension)) {
        return extension;
      }
    }
    return '.img';
  }

  Future<void> _maybePrune() async {
    final now = _clock();
    final last = _lastPruneAt;
    if (last != null && now.difference(last) < _pruneInterval) {
      return;
    }
    _lastPruneAt = now;
    await prune();
  }

  Future<void> _deleteQuietly(File file) async {
    try {
      if (await file.exists()) {
        await file.delete();
      }
    } on FileSystemException catch (error) {
      _onError('删除图片缓存文件失败', error);
    }
  }

  static void _logDebug(String message, Object? error) {
    AppLogger.instance.debug(message, error: error);
  }
}

/// 应用级图片缓存实例；目录与数据库一致，放在非 C 盘数据目录。
final DiskImageCache appDiskImageCache = DiskImageCache(
  rootDir: p.join(BackendPaths.resolve().dataDir, 'cache', 'images'),
);
