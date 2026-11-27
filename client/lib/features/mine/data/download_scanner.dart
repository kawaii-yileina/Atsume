import 'dart:io';

import 'package:path/path.dart' as p;

import '../model/mine_models.dart';

/// 扫描下载目录下的作品文件夹。
///
/// 下载服务只按“标题/序号.jpg”落盘，没有单独的下载记录表；
/// 「我的」页直接读目录，既不会和真实文件对不上，也不需要维护第二份状态。
class DownloadScanner {
  const DownloadScanner();

  Future<List<DownloadFolderEntry>> scan(String root) async {
    final directory = Directory(root);
    if (!await directory.exists()) {
      return const <DownloadFolderEntry>[];
    }
    final folders = <DownloadFolderEntry>[];
    await for (final entity in directory.list(followLinks: false)) {
      if (entity is! Directory) {
        continue;
      }
      final entry = await _scanFolder(entity);
      if (entry != null) {
        folders.add(entry);
      }
    }
    folders.sort((a, b) {
      final left = a.modifiedAt ?? DateTime.fromMillisecondsSinceEpoch(0);
      final right = b.modifiedAt ?? DateTime.fromMillisecondsSinceEpoch(0);
      return right.compareTo(left);
    });
    return folders;
  }

  Future<DownloadFolderEntry?> _scanFolder(Directory folder) async {
    var fileCount = 0;
    var totalBytes = 0;
    DateTime? modifiedAt;
    try {
      await for (final entity in folder.list(
        recursive: true,
        followLinks: false,
      )) {
        if (entity is! File) {
          continue;
        }
        // `.part` 是下载中途的临时文件，不计入作品内容。
        if (p.extension(entity.path).toLowerCase() == '.part') {
          continue;
        }
        final stat = await entity.stat();
        fileCount++;
        totalBytes += stat.size;
        final modified = stat.modified;
        if (modifiedAt == null || modified.isAfter(modifiedAt)) {
          modifiedAt = modified;
        }
      }
    } on FileSystemException {
      // 单个目录读不动时跳过，不影响其他作品文件夹。
      return null;
    }
    if (fileCount == 0) {
      return null;
    }
    return DownloadFolderEntry(
      path: folder.path,
      name: p.basename(folder.path),
      fileCount: fileCount,
      totalBytes: totalBytes,
      modifiedAt: modifiedAt,
    );
  }
}
