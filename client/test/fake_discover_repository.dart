import 'dart:async';

import 'package:nexus_desktop/features/discover/data/discover_repository.dart';
import 'package:nexus_desktop/features/discover/model/discover_models.dart';

/// 发现页测试仓库：不访问本地服务，直接返回给定数据。
class FakeDiscoverRepository implements DiscoverRepository {
  FakeDiscoverRepository({
    this.feed = const DiscoverFeed(),
    this.dramaFeed = const DiscoverDramaFeed(),
    this.dramaError,
    this.dramaCompleter,
    this.animeError,
    this.animeCompleter,
    this.archiveFeed = const DiscoverArchiveFeed(),
    this.archiveError,
    this.archiveCompleter,
  });

  DiscoverFeed feed;
  DiscoverDramaFeed dramaFeed;
  Object? dramaError;

  /// 影视加载挂起，用于验证缓存先显示、网络随后替换。
  Completer<DiscoverDramaFeed>? dramaCompleter;

  /// 番剧加载失败或挂起，用于验证缓存首屏与后台更新提示。
  Object? animeError;
  Completer<DiscoverFeed>? animeCompleter;

  DiscoverArchiveFeed archiveFeed;
  Object? archiveError;

  /// 往季加载挂起，用于验证缓存先显示。
  Completer<DiscoverArchiveFeed>? archiveCompleter;

  /// 记录每次往季请求的年份，用来验证多选和懒加载。
  final List<Set<int>> archiveRequests = <Set<int>>[];

  /// 最近一次往季请求的页数，0 表示交给后端使用默认值。
  int lastArchivePages = 0;

  @override
  Future<DiscoverFeed> loadAnime() async {
    final completer = animeCompleter;
    if (completer != null) {
      return completer.future;
    }
    if (animeError != null) {
      throw animeError!;
    }
    return feed;
  }

  @override
  Future<DiscoverFeed> refreshAnime() async {
    if (animeError != null) {
      throw animeError!;
    }
    return feed;
  }

  @override
  Future<DiscoverDramaFeed> loadDrama() async {
    final completer = dramaCompleter;
    if (completer != null) {
      return completer.future;
    }
    if (dramaError != null) {
      throw dramaError!;
    }
    return dramaFeed;
  }

  @override
  Future<DiscoverDramaFeed> refreshDrama() async {
    if (dramaError != null) {
      throw dramaError!;
    }
    return dramaFeed;
  }

  @override
  Future<DiscoverArchiveFeed> loadArchive(
    Set<int> years, {
    int pages = 0,
  }) async {
    archiveRequests.add(Set<int>.from(years));
    lastArchivePages = pages;
    final completer = archiveCompleter;
    if (completer != null) {
      return completer.future;
    }
    if (archiveError != null) {
      throw archiveError!;
    }
    return archiveFeed;
  }

  @override
  Future<DiscoverArchiveFeed> refreshArchive(
    Set<int> years, {
    int pages = 0,
  }) async {
    archiveRequests.add(Set<int>.from(years));
    lastArchivePages = pages;
    if (archiveError != null) {
      throw archiveError!;
    }
    return archiveFeed;
  }

  /// 测试可以显式给出快照；默认没有缓存，保持原有行为。
  DiscoverFeed? cachedAnime;
  DiscoverDramaFeed? cachedDrama;
  DiscoverArchiveFeed? cachedArchive;

  /// 读取快照的次数，用来验证缓存只在首次加载前读一次。
  int cachedAnimeReads = 0;

  @override
  Future<DiscoverFeed?> loadCachedAnime() async {
    cachedAnimeReads++;
    return cachedAnime;
  }

  @override
  Future<DiscoverDramaFeed?> loadCachedDrama() async => cachedDrama;

  @override
  Future<DiscoverArchiveFeed?> loadCachedArchive(Set<int> years) async =>
      cachedArchive;
}
