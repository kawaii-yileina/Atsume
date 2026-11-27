import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:path/path.dart' as p;

import '../../../core/backend/backend_controller.dart';
import '../../../core/logging/app_logger.dart';

/// 发现页各接口的本地快照。
///
/// 为什么存原始 JSON 而不是解析后的对象：后端返回的图片地址可能是
/// `/api/image/proxy?...` 这种相对地址，启动时端口可能变化，必须每次重新补全；
/// 直接存原始响应还能省掉一套手写序列化，字段跟随后端自动对齐。
///
/// 快照只用于"先显示上次内容"，是否仍然新鲜由页面上的“数据更新于 …”说明，
/// 因此这里只做天数上限，避免把几个月前的内容当成当前数据。
class DiscoverCacheStore {
  DiscoverCacheStore({required this.dataDir});

  final String dataDir;

  /// 快照格式版本；字段变化时直接丢弃旧文件，避免解析出半套数据。
  static const int _formatVersion = 3;

  /// 超过这个天数的快照不再展示；发现页数据通常一周内就有变化。
  static const Duration _maxAge = Duration(days: 7);

  String get cacheDir => p.join(dataDir, 'cache', 'discover');

  String animePath() => p.join(cacheDir, 'anime.json');

  String dramaPath() => p.join(cacheDir, 'drama.json');

  /// 年份不同就是不同的一份数据，key 里带上排好序的年份。
  String archivePath(Set<int> years) {
    final ordered = years.toList()
      ..sort((left, right) => right.compareTo(left));
    return p.join(cacheDir, 'archive-${ordered.join('-')}.json');
  }

  Future<Map<String, dynamic>?> loadAnime() => _load(animePath());

  Future<void> saveAnime(Map<String, dynamic> data) => _save(animePath(), data);

  Future<Map<String, dynamic>?> loadDrama() => _load(dramaPath());

  Future<void> saveDrama(Map<String, dynamic> data) => _save(dramaPath(), data);

  Future<Map<String, dynamic>?> loadArchive(Set<int> years) {
    if (years.isEmpty) {
      return Future<Map<String, dynamic>?>.value();
    }
    return _load(archivePath(years));
  }

  Future<void> saveArchive(Set<int> years, Map<String, dynamic> data) {
    if (years.isEmpty) {
      return Future<void>.value();
    }
    return _save(archivePath(years), data);
  }

  /// 清掉旧格式快照；新格式写入失败也不影响页面。
  Future<void> removeLegacyHotSnapshot() async {
    final legacy = File(p.join(dataDir, 'cache', 'discover-hot.json'));
    try {
      if (await legacy.exists()) {
        await legacy.delete();
      }
    } on FileSystemException catch (error) {
      AppLogger.instance.debug('删除旧版发现页缓存失败', error: error);
    }
  }

  Future<Map<String, dynamic>?> _load(String path) async {
    final file = File(path);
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
      if (savedAt == null || DateTime.now().difference(savedAt) > _maxAge) {
        return null;
      }
      final data = decoded['data'];
      return data is Map<String, dynamic> ? data : null;
    } catch (error) {
      // 缓存损坏时直接忽略，下一次成功加载会覆盖它。
      AppLogger.instance.debug('读取发现页缓存失败', error: error);
      return null;
    }
  }

  Future<void> _save(String path, Map<String, dynamic> data) async {
    if (data.isEmpty) {
      return;
    }
    final payload = <String, Object?>{
      'version': _formatVersion,
      'savedAt': DateTime.now().toIso8601String(),
      'data': data,
    };
    try {
      final file = File(path);
      await file.parent.create(recursive: true);
      final temp = File('${file.path}.tmp');
      await temp.writeAsString(jsonEncode(payload), flush: true);
      if (await file.exists()) {
        await file.delete();
      }
      await temp.rename(file.path);
    } catch (error) {
      // 缓存只影响下次首屏，写失败不能让发现页本身失败。
      AppLogger.instance.debug('写入发现页缓存失败', error: error);
    }
  }
}

final Provider<DiscoverCacheStore> discoverCacheStoreProvider =
    Provider<DiscoverCacheStore>((ref) {
      final dataDir = ref.watch(backendServiceProvider).paths.dataDir;
      return DiscoverCacheStore(dataDir: dataDir);
    });
