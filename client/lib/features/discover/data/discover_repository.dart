import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/backend/backend_controller.dart';
import '../../../core/backend/local_api_client.dart';
import '../model/discover_models.dart';
import 'discover_cache.dart';

/// 发现页数据接口。
abstract interface class DiscoverRepository {
  Future<DiscoverFeed> loadAnime();

  Future<DiscoverFeed> refreshAnime();

  Future<DiscoverDramaFeed> loadDrama();

  Future<DiscoverDramaFeed> refreshDrama();

  Future<DiscoverArchiveFeed> loadArchive(Set<int> years, {int pages = 0});

  Future<DiscoverArchiveFeed> refreshArchive(Set<int> years, {int pages = 0});

  /// 读取上一次成功加载的快照；没有或已过期时返回 null。
  Future<DiscoverFeed?> loadCachedAnime();

  Future<DiscoverDramaFeed?> loadCachedDrama();

  Future<DiscoverArchiveFeed?> loadCachedArchive(Set<int> years);
}

final Provider<DiscoverRepository> discoverRepositoryProvider =
    Provider<DiscoverRepository>((ref) {
      return HttpDiscoverRepository(
        client: ref.watch(localApiClientProvider),
        cache: ref.watch(discoverCacheStoreProvider),
      );
    });

class HttpDiscoverRepository implements DiscoverRepository {
  HttpDiscoverRepository({required this.client, this.cache});

  final DiscoverCacheStore? cache;
  final LocalApiClient client;

  @override
  Future<DiscoverFeed> loadAnime() async {
    final data = await client.request(
      'GET',
      '/discover/anime',
      timeout: const Duration(seconds: 20),
    );
    final feed = _parse(data);
    _saveAnime(data);
    return feed;
  }

  @override
  Future<DiscoverFeed> refreshAnime() async {
    final data = await client.request(
      'POST',
      '/discover/refresh',
      timeout: const Duration(seconds: 30),
    );
    final feed = _parse(data);
    _saveAnime(data);
    return feed;
  }

  /// 快照只用于下一次启动页，写失败不影响本次结果。
  ///
  /// 只保存确实有内容的响应：上游超时、后端返回空列表时如果也写，
  /// 会把上次的好快照覆盖成空文件。
  void _saveAnime(dynamic data) {
    final cacheStore = cache;
    if (cacheStore == null || data is! Map<String, dynamic>) {
      return;
    }
    final hot = data['hot'];
    final week = data['week'];
    final hasHot = hot is List && hot.isNotEmpty;
    final hasWeek =
        week is List &&
        week.any(
          (day) =>
              day is Map &&
              (day['items'] is List) &&
              (day['items'] as List).isNotEmpty,
        );
    if (!hasHot && !hasWeek) {
      return;
    }
    unawaited(cacheStore.saveAnime(data));
  }

  @override
  Future<DiscoverFeed?> loadCachedAnime() async {
    final raw = await cache?.loadAnime();
    if (raw == null) {
      return null;
    }
    final feed = _parse(raw);
    return feed.hasContent ? feed : null;
  }

  @override
  Future<DiscoverDramaFeed?> loadCachedDrama() async {
    final raw = await cache?.loadDrama();
    if (raw == null) {
      return null;
    }
    final feed = _parseDrama(raw);
    return feed.items.isEmpty ? null : feed;
  }

  @override
  Future<DiscoverArchiveFeed?> loadCachedArchive(Set<int> years) async {
    final raw = await cache?.loadArchive(years);
    if (raw == null) {
      return null;
    }
    final feed = _parseArchive(raw);
    return feed.items.isEmpty ? null : feed;
  }

  @override
  Future<DiscoverDramaFeed> loadDrama() async {
    final data = await client.request(
      'GET',
      '/discover/drama',
      // 首次打开可能同步抓两页外部接口，给足等待时间；页面期间显示加载态
      timeout: const Duration(seconds: 40),
    );
    _saveDrama(data);
    return _parseDrama(data);
  }

  @override
  Future<DiscoverDramaFeed> refreshDrama() async {
    final data = await client.request(
      'POST',
      '/discover/drama/refresh',
      timeout: const Duration(seconds: 40),
    );
    _saveDrama(data);
    return _parseDrama(data);
  }

  void _saveDrama(dynamic data) {
    final cacheStore = cache;
    if (cacheStore == null || data is! Map<String, dynamic>) {
      return;
    }
    final items = data['items'];
    if (items is! List || items.isEmpty) {
      return;
    }
    unawaited(cacheStore.saveDrama(data));
  }

  @override
  Future<DiscoverArchiveFeed> loadArchive(
    Set<int> years, {
    int pages = 0,
  }) async {
    final data = await client.request(
      'GET',
      '/discover/archive',
      query: _archiveQuery(years, pages),
      // 每个年份要抓多页外部接口，多选年份时等待会更久；页面期间保持加载态
      timeout: const Duration(seconds: 45),
    );
    _saveArchive(years, data, pages: pages);
    return _parseArchive(data);
  }

  @override
  Future<DiscoverArchiveFeed> refreshArchive(
    Set<int> years, {
    int pages = 0,
  }) async {
    final data = await client.request(
      'POST',
      '/discover/archive/refresh',
      query: _archiveQuery(years, pages),
      timeout: const Duration(seconds: 45),
    );
    _saveArchive(years, data, pages: pages);
    return _parseArchive(data);
  }

  /// 只有首屏（未翻页）才写快照：翻页结果依赖当时的顺序，存下来容易错位。
  void _saveArchive(Set<int> years, dynamic data, {required int pages}) {
    final cacheStore = cache;
    if (cacheStore == null || pages > 0 || data is! Map<String, dynamic>) {
      return;
    }
    final items = data['items'];
    if (items is! List || items.isEmpty) {
      return;
    }
    unawaited(cacheStore.saveArchive(years, data));
  }

  /// 年份排序后拼进查询参数，保证同样的选择命中同一份缓存。
  ///
  /// 查询串必须走 `query` 而不是拼进 path，否则 `?` 会被转义成 `%3F`。
  Map<String, String>? _archiveQuery(Set<int> years, int pages) {
    if (years.isEmpty) {
      return null;
    }
    final ordered = years.toList()
      ..sort((left, right) => right.compareTo(left));
    return <String, String>{
      'years': ordered.join(','),
      if (pages > 0) 'pages': '$pages',
    };
  }

  DiscoverFeed _parse(dynamic data) {
    final map = data is Map<String, dynamic> ? data : <String, dynamic>{};
    // 后端通常返回绝对地址；保留一次补全，兼容将来改成图片代理的相对地址
    return DiscoverFeed.fromJson(map, resolveCover: client.absoluteUrl);
  }

  DiscoverDramaFeed _parseDrama(dynamic data) {
    final map = data is Map<String, dynamic> ? data : <String, dynamic>{};
    return DiscoverDramaFeed.fromJson(map, resolveCover: client.absoluteUrl);
  }

  DiscoverArchiveFeed _parseArchive(dynamic data) {
    final map = data is Map<String, dynamic> ? data : <String, dynamic>{};
    return DiscoverArchiveFeed.fromJson(map, resolveCover: client.absoluteUrl);
  }
}
