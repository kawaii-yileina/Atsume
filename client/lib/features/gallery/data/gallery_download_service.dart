import 'dart:async';
import 'dart:io';

import 'package:path/path.dart' as p;

import '../../../core/backend/local_api_auth.dart';
import '../model/gallery_models.dart';

/// 图集下载结果：保存成功的张数、失败清单和是否被用户取消。
class GalleryDownloadResult {
  const GalleryDownloadResult({
    required this.folderPath,
    required this.saved,
    required this.failed,
    required this.cancelled,
  });

  final String folderPath;
  final int saved;
  final List<String> failed;
  final bool cancelled;
}

/// 图集下载：图片逐张保存，能拿到直链的视频保存原文件。
///
/// 保存目录由设置决定；目录名带来源和内容键短哈希，
/// 同名图集不会互相覆盖，同一图集重复下载仍会落到同一目录。
class GalleryDownloadService {
  const GalleryDownloadService();

  static const Set<String> _videoExtensions = <String>{
    '.mp4',
    '.webm',
    '.mov',
    '.mkv',
    '.m4v',
  };

  /// 只允许这些扩展名落盘。
  ///
  /// 扩展名来自远端 URL，不能直接信任：恶意图集可以返回 01.exe / 01.bat，
  /// 用户双击就变成执行任意文件。未知类型统一回落到安全的默认扩展名。
  static const Set<String> _imageExtensions = <String>{
    '.jpg',
    '.jpeg',
    '.png',
    '.webp',
    '.gif',
    '.avif',
    '.bmp',
  };

  static final Set<String> _safeExtensions = <String>{
    ..._imageExtensions,
    ..._videoExtensions,
  };

  Future<GalleryDownloadResult> downloadImages({
    required GalleryDetail detail,
    required String directory,
    void Function(int done, int total)? onProgress,
    bool Function()? shouldCancel,
  }) async {
    final images = detail.images;
    if (images.isEmpty) {
      throw const GalleryDownloadException('这组图集没有可下载的图片');
    }
    final folder = await _prepareFolder(
      directory,
      detail.title.isEmpty ? '未命名图集' : detail.title,
      _detailKey(detail),
    );
    onProgress?.call(0, images.length);
    final failed = <String>[];
    var saved = 0;
    var cancelled = false;
    for (var i = 0; i < images.length; i++) {
      if (shouldCancel?.call() ?? false) {
        cancelled = true;
        break;
      }
      final media = images[i];
      final extension = _extensionFor(media.url, fallback: '.jpg');
      final name = '${(i + 1).toString().padLeft(2, '0')}$extension';
      try {
        await _downloadToFile(media.url, p.join(folder.path, name));
        saved++;
      } on GalleryDownloadException catch (error) {
        // 单张失败不中止整组：记录原因，继续下载后面的图片。
        failed.add('第 ${i + 1} 张：${error.message}');
      } on FileSystemException catch (error) {
        failed.add('第 ${i + 1} 张：写入失败（${error.message}）');
      }
      onProgress?.call(i + 1, images.length);
    }
    return GalleryDownloadResult(
      folderPath: folder.path,
      saved: saved,
      failed: failed,
      cancelled: cancelled,
    );
  }

  Future<String> downloadImage({
    required GalleryMedia media,
    required String directory,
    required String title,
    required int index,
    String sourceUrl = '',
  }) async {
    final folder = await _prepareFolder(directory, title,
        sourceUrl.isEmpty ? media.url : '$sourceUrl|$title');
    final extension = _extensionFor(media.url, fallback: '.jpg');
    final name = '${(index + 1).toString().padLeft(2, '0')}$extension';
    await _downloadToFile(media.url, p.join(folder.path, name));
    return folder.path;
  }

  /// 只下载能确定是文件直链的视频；iframe/播放器页不假装成视频文件。
  Future<String> downloadVideo({
    required GalleryMedia media,
    required String directory,
    required String title,
    required int index,
    String sourceUrl = '',
  }) async {
    final extension = _extensionFor(media.url, fallback: '');
    if (!_videoExtensions.contains(extension)) {
      throw const GalleryDownloadException(
        '这个视频是源站内嵌播放器，没有可直接保存的文件地址。可以先收藏，再回到源站观看。',
      );
    }
    final folder = await _prepareFolder(directory, title,
        sourceUrl.isEmpty ? media.url : '$sourceUrl|$title');
    final name = 'video-${(index + 1).toString().padLeft(2, '0')}$extension';
    await _downloadToFile(media.url, p.join(folder.path, name));
    return folder.path;
  }

  bool isDirectVideo(GalleryMedia media) {
    return _videoExtensions.contains(_extensionFor(media.url, fallback: ''));
  }

  Future<Directory> _prepareFolder(
    String directory,
    String title,
    String key,
  ) async {
    final safeTitle = _safeFileName(title);
    final base = safeTitle.isEmpty ? '未命名图集' : safeTitle;
    // 同名图集来自不同站点或不同作品时不能互相覆盖：目录名带上来源和内容键短哈希。
    final folder = Directory(p.join(directory, '$base [${_sourceLabel(key)}-${_shortHash(key)}]'));
    await folder.create(recursive: true);
    return folder;
  }

  /// 图集的内容键：优先用源页地址，缺失时退回第一张图片地址。
  String _detailKey(GalleryDetail detail) {
    if (detail.sourceUrl.isNotEmpty) {
      return '${detail.sourceUrl}|${detail.title}';
    }
    final first = detail.images.isEmpty ? '' : detail.images.first.url;
    return '$first|${detail.title}';
  }

  /// 目录名里的来源标识：取源页主机名并去掉 www.，失败时用 gallery。
  String _sourceLabel(String key) {
    final uri = Uri.tryParse(key.split('|').first);
    final host = uri == null ? '' : uri.host.toLowerCase();
    if (host.isEmpty) {
      return 'gallery';
    }
    return _safeFileName(host.replaceFirst(RegExp(r'^www\.'), ''));
  }

  /// FNV-1a 32 位短哈希，只用于目录区分，不作为安全哈希。
  String _shortHash(String value) {
    var hash = 0x811c9dc5;
    for (final unit in value.codeUnits) {
      hash ^= unit;
      hash = (hash * 0x01000193) & 0xFFFFFFFF;
    }
    return hash.toRadixString(16).padLeft(8, '0').substring(0, 6);
  }

  Future<void> _downloadToFile(String url, String target) async {
    final uri = Uri.tryParse(url);
    if (uri == null || (uri.scheme != 'http' && uri.scheme != 'https')) {
      throw const GalleryDownloadException('下载地址不合法');
    }
    final client = HttpClient()
      ..connectionTimeout = const Duration(seconds: 10);
    File? partFile;
    try {
      final request = await client
          .getUrl(uri)
          .timeout(const Duration(seconds: 15));
      request.headers.set(
        HttpHeaders.userAgentHeader,
        'Mozilla/5.0 (Windows NT 10.0; Win64; x64) Atsume/1.0',
      );
      // 图集图片走本地图片代理，需要带令牌；外站直链不受影响。
      LocalApiAuth.headersForUri(uri).forEach((name, value) {
        request.headers.set(name, value);
      });
      final response = await request.close().timeout(
        const Duration(seconds: 30),
      );
      if (response.statusCode != HttpStatus.ok) {
        throw GalleryDownloadException('下载失败（HTTP ${response.statusCode}）');
      }
      var actualTarget = target;
      final contentType = response.headers.contentType;
      if (contentType != null) {
        // 有的站点会用 200 返回登录页或验证页；不把这种网页存成图片/视频。
        if (contentType.mimeType.toLowerCase() == 'text/html') {
          throw const GalleryDownloadException(
            '下载地址返回的是网页而不是文件，可能需要在源站登录或完成验证',
          );
        }
        final extension = _extensionForContentType(contentType.mimeType);
        if (extension != null && p.extension(target) != extension) {
          actualTarget = p.setExtension(target, extension);
        }
      }
      // 先写唯一命名的 .part 再改名：中途失败不会留下伪装成完整文件的半截文件，
      // 并发下载同一张图也不会互相写坏同一个临时文件。
      partFile = File(
        '$actualTarget.${DateTime.now().microsecondsSinceEpoch}.part',
      );
      final sink = partFile.openWrite();
      try {
        // 响应头到了不代表正文会持续传输，正文读取同样必须有超时。
        await response.timeout(const Duration(seconds: 60)).pipe(sink);
      } finally {
        await sink.close();
      }
      if (await partFile.length() == 0) {
        throw const GalleryDownloadException('下载到的文件为空');
      }
      final targetFile = File(actualTarget);
      await _replaceFile(partFile, targetFile);
      partFile = null;
    } on SocketException {
      throw const GalleryDownloadException('无法连接下载地址，请检查网络后重试');
    } on TimeoutException {
      throw const GalleryDownloadException('下载超时，请稍后重试');
    } on IOException catch (error) {
      // HttpException、TlsException、连接中途被重置等都属于 IOException。
      // 必须在这里转换成单张失败，否则会越过整组下载的逐张错误处理，导致整组中止。
      throw GalleryDownloadException('网络连接中断或响应不完整：$error');
    } finally {
      client.close(force: true);
      if (partFile != null) {
        try {
          if (await partFile.exists()) {
            await partFile.delete();
          }
        } on FileSystemException {
          // 清理失败不覆盖真正的下载错误。
        }
      }
    }
  }

  /// 用临时文件替换目标文件，失败时恢复旧文件。
  ///
  /// 不能先删旧文件再改名：改名被杀毒软件/索引器锁住时，用户原来的图片就没了。
  Future<void> _replaceFile(File source, File target) async {
    File? backup;
    if (await target.exists()) {
      backup = File('${target.path}.${DateTime.now().microsecondsSinceEpoch}.old');
      await target.rename(backup.path);
    }
    try {
      await source.rename(target.path);
    } on FileSystemException {
      // 新文件没能就位时，把旧文件改回去，保证不丢用户已有数据。
      if (backup != null && await backup.exists() && !await target.exists()) {
        try {
          await backup.rename(target.path);
        } on FileSystemException {
          // 恢复也失败时保留 .old 文件，至少数据还在磁盘上。
        }
      }
      rethrow;
    }
    if (backup != null) {
      try {
        if (await backup.exists()) {
          await backup.delete();
        }
      } on FileSystemException {
        // 旧文件清理失败不影响本次下载，残留文件可以下次清理。
      }
    }
  }

  String? _extensionForContentType(String? mimeType) {
    return switch (mimeType) {
      'image/png' => '.png',
      'image/webp' => '.webp',
      'image/gif' => '.gif',
      'image/avif' => '.avif',
      'image/bmp' => '.bmp',
      'image/jpeg' => '.jpg',
      'video/mp4' => '.mp4',
      'video/webm' => '.webm',
      _ => null,
    };
  }

  String _extensionFor(String url, {required String fallback}) {
    final uri = Uri.tryParse(url);
    final extension = uri == null ? '' : p.extension(uri.path).toLowerCase();
    if (extension.isNotEmpty && extension.length <= 6 && _safeExtensions.contains(extension)) {
      return extension;
    }
    return fallback;
  }

  String _safeFileName(String value) {
    final cleaned = value
        .replaceAll(RegExp(r'[\\/:*?"<>|]'), ' ')
        .replaceAll('..', ' ')
        .replaceAll(RegExp(r'\s+'), ' ')
        // Windows 不允许文件名以点或空格结尾。
        .replaceAll(RegExp(r'[. ]+$'), '')
        .trim();
    if (cleaned.isEmpty || cleaned == '.' || cleaned == '..') {
      return '';
    }
    // CON、NUL、COM1-9、LPT1-9 是 Windows 保留设备名，不能作为目录名。
    // Windows 把 CON.txt、COM1.jpg 也当成设备，所以按第一个点前的主干判断。
    final reserved = RegExp(
      r'^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])$',
      caseSensitive: false,
    );
    if (reserved.hasMatch(cleaned.split('.').first)) {
      return '未命名图集';
    }
    if (cleaned.length <= 60) {
      return cleaned;
    }
    return cleaned.substring(0, 60);
  }
}

class GalleryDownloadException implements Exception {
  const GalleryDownloadException(this.message);

  final String message;

  @override
  String toString() => message;
}
