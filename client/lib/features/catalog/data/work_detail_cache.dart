import 'dart:convert';
import 'dart:io';

import 'package:crypto/crypto.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:path/path.dart' as p;

import '../../../core/backend/backend_controller.dart';
import '../../../core/logging/app_logger.dart';
import '../model/work_models.dart';

/// 作品详情的本地快照。
///
/// 打开看过的作品时先用它出内容，再在后台重新拉一次：
/// 源站随时可能加新集，所以**永远不把快照当成最终结果**；
/// [staleAfter] 只用来决定要不要提示“正在获取最新剧集”。
class CachedWorkDetail {
  const CachedWorkDetail({required this.data, required this.savedAt});

  final Map<String, dynamic> data;

  final DateTime savedAt;

  /// 是否已经过了“可以直接信”的窗口；超过就提示正在刷新。
  bool get isStale =>
      DateTime.now().difference(savedAt) > WorkDetailCacheStore.staleAfter;
}

/// 详情快照存储：一个作品一个 JSON 文件，按 7 天上限清理。
class WorkDetailCacheStore {
  WorkDetailCacheStore({required this.dataDir});

  final String dataDir;

  /// 剧集列表超过这个时间就认为可能过期，界面提示正在获取最新剧集。
  static const Duration staleAfter = Duration(hours: 2);

  /// 超过这个时间的详情不再展示，避免打开一个已经过气的页面。
  static const Duration maxAge = Duration(days: 7);

  static const int _formatVersion = 1;

  String get cacheDir => p.join(dataDir, 'cache', 'work-details');

  String pathFor({
    required String url,
    required String title,
    WorkType type = WorkType.anime,
  }) {
    // 分组作品可能没有具体 url，用「类型 + 标题」兜底，保证同一作品命中同一份缓存。
    final identity = url.trim().isNotEmpty
        ? '${type.value}|${url.trim()}'
        : '${type.value}|${title.trim().toLowerCase()}';
    final digest = sha256.convert(utf8.encode(identity)).toString();
    return p.join(cacheDir, digest.substring(0, 2), '$digest.json');
  }

  Future<CachedWorkDetail?> load({
    required String url,
    required String title,
    WorkType type = WorkType.anime,
  }) async {
    final file = File(pathFor(url: url, title: title, type: type));
    if (!await file.exists()) {
      return null;
    }
    try {
      final decoded = jsonDecode(await file.readAsString());
      if (decoded is! Map<String, dynamic>) {
        return null;
      }
      if ((decoded['version'] as num?)?.toInt() != _formatVersion) {
        return null;
      }
      final savedAt = DateTime.tryParse(decoded['savedAt'] as String? ?? '');
      final data = decoded['data'];
      if (savedAt == null || data is! Map<String, dynamic>) {
        return null;
      }
      if (DateTime.now().difference(savedAt) > maxAge) {
        return null;
      }
      return CachedWorkDetail(data: data, savedAt: savedAt);
    } catch (error) {
      AppLogger.instance.debug('读取作品详情缓存失败', error: error);
      return null;
    }
  }

  Future<void> save({
    required String url,
    required String title,
    required WorkType type,
    required Map<String, dynamic> data,
  }) async {
    if (data.isEmpty) {
      return;
    }
    final file = File(pathFor(url: url, title: title, type: type));
    try {
      await file.parent.create(recursive: true);
      final temp = File('${file.path}.tmp');
      await temp.writeAsString(
        jsonEncode(<String, Object?>{
          'version': _formatVersion,
          'savedAt': DateTime.now().toIso8601String(),
          'data': data,
        }),
        flush: true,
      );
      if (await file.exists()) {
        await file.delete();
      }
      await temp.rename(file.path);
    } catch (error) {
      AppLogger.instance.debug('写入作品详情缓存失败', error: error);
    }
  }

  /// 清空全部详情快照；设置页清理缓存时调用。
  Future<void> clear() async {
    try {
      final directory = Directory(cacheDir);
      if (await directory.exists()) {
        await directory.delete(recursive: true);
      }
    } on FileSystemException catch (error) {
      AppLogger.instance.debug('清空作品详情缓存失败', error: error);
    }
  }
}

final Provider<WorkDetailCacheStore> workDetailCacheStoreProvider =
    Provider<WorkDetailCacheStore>((ref) {
      final dataDir = ref.watch(backendServiceProvider).paths.dataDir;
      return WorkDetailCacheStore(dataDir: dataDir);
    });
