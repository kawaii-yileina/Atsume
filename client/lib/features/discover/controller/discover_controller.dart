import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../data/discover_repository.dart';
import '../model/discover_filter.dart';
import '../model/discover_models.dart';

/// 发现页的加载状态。
enum DiscoverPhase { loading, ready, failed }

/// 番剧区的三个视图：今日放送、本季热门和往季番剧。
///
/// 三个内容量都很大，放在同一页会互相挤占；分成页签后各自都能占满首屏。
enum DiscoverFeedSection {
  today('今日放送'),
  hot('本季热门'),
  archive('往季番剧');

  const DiscoverFeedSection(this.label);

  final String label;
}

/// 发现页的一级内容类型。第一版只有番剧和影视，小说/漫画后续续在这一排。
enum DiscoverContentType {
  anime('番剧'),
  drama('影视');

  const DiscoverContentType(this.label);

  final String label;
}

/// 开发期直达发现页某个内容类型（`--discover=drama`），用于截图和走查。
final Provider<DiscoverContentType> discoverInitialContentTypeProvider =
    Provider<DiscoverContentType>((ref) => DiscoverContentType.anime);

/// 开发期直达番剧某个页签（`--discover=today` / `--discover=archive`）。
/// 默认是「本季热门」：内容几天不变，启动时可以先用本地快照渲染。
final Provider<DiscoverFeedSection> discoverInitialSectionProvider =
    Provider<DiscoverFeedSection>((ref) => DiscoverFeedSection.hot);

/// 发现页状态：数据、选中星期、页签、内容类型和影视分类。
class DiscoverController extends ChangeNotifier {
  DiscoverController({
    required this.repository,
    DateTime? now,
    DiscoverContentType initialContentType = DiscoverContentType.anime,
    DiscoverFeedSection initialSection = DiscoverFeedSection.today,
  }) : _weekday = (now ?? DateTime.now()).weekday,
       _defaultArchiveYear = (now ?? DateTime.now()).year - 1,
       _archiveYears = <int>{(now ?? DateTime.now()).year - 1},
       _contentType = initialContentType,
       _section = initialSection;

  final DiscoverRepository repository;

  DiscoverPhase _phase = DiscoverPhase.loading;
  DiscoverPhase get phase => _phase;

  DiscoverFeed? _feed;
  DiscoverFeed? get feed => _feed;

  String? _loadError;
  String? get loadError => _loadError;

  /// 显示的是本地快照时的后台更新失败；不影响已展示的榜单，只给一条可重试提示。
  String? _updateError;
  String? get updateError => _updateError;

  bool _showingCachedAnime = false;

  /// 当前番剧数据是否来自本地快照（后端数据还没到或更新失败）。
  bool get showingCachedAnime => _showingCachedAnime;

  /// 手动刷新失败时的提示；不影响已经显示的数据。
  String? _actionError;
  String? get actionError => _actionError;

  bool _refreshing = false;
  bool get refreshing => _refreshing;

  DiscoverFeedSection _section;
  DiscoverFeedSection get section => _section;

  int _weekday;
  int get weekday => _weekday;

  DiscoverFilter _filter = DiscoverFilter.empty;
  DiscoverFilter get filter => _filter;

  DiscoverContentType _contentType = DiscoverContentType.anime;
  DiscoverContentType get contentType => _contentType;

  DiscoverDramaFeed? _dramaFeed;
  DiscoverDramaFeed? get dramaFeed => _dramaFeed;

  bool _dramaLoading = false;
  bool get dramaLoading => _dramaLoading;

  /// 是否已经从后端拿到过影视数据；缓存占位不算，避免缓存命中后不再请求。
  bool _dramaLoadedFromNetwork = false;

  String? _dramaError;
  String? get dramaError => _dramaError;

  DramaCategory _dramaCategory = DramaCategory.all;
  DramaCategory get dramaCategory => _dramaCategory;

  /// 影视列表：后端已按上架时间倒序，这里只按电影/连续剧分类过滤。
  List<DiscoverDrama> get dramaItems =>
      _dramaFeed?.itemsOf(_dramaCategory) ?? const <DiscoverDrama>[];

  /// 往季番剧默认显示的年份（去年）。今年仍在放送表里，不重复出现在往季。
  final int _defaultArchiveYear;
  int get defaultArchiveYear => _defaultArchiveYear;

  Set<int> _archiveYears;
  Set<int> get archiveYears => Set<int>.unmodifiable(_archiveYears);

  DiscoverArchiveFeed? _archiveFeed;
  DiscoverArchiveFeed? get archiveFeed => _archiveFeed;

  bool _archiveLoading = false;
  bool get archiveLoading => _archiveLoading;

  String? _archiveError;
  String? get archiveError => _archiveError;

  /// 已经加载过数据的年份；切换年份时用来判断要不要重新请求。
  Set<int> _archiveLoadedYears = <int>{};

  /// 当前每个年份已经加载的页数，0 表示交给后端使用默认首屏页数。
  int _archivePages = 0;

  bool get archiveHasMore => _archiveFeed?.hasMore ?? false;

  /// 可选年份：后端返回后以它为准，首次加载前按「去年到 1990」补齐。
  List<int> get archiveAvailableYears {
    final fromServer = _archiveFeed?.availableYears ?? const <int>[];
    if (fromServer.isNotEmpty) {
      return fromServer;
    }
    return <int>[
      for (int year = _defaultArchiveYear; year >= 1990; year--) year,
    ];
  }

  /// 未筛选的往季条目，筛选面板的作品数按这份数据统计。
  List<DiscoverAnime> get rawArchiveItems =>
      _archiveFeed?.items ?? const <DiscoverAnime>[];

  /// 往季条目只按题材/来源/地区过滤；年份已经在请求时由后端处理。
  List<DiscoverAnime> get archiveItems =>
      rawArchiveItems.where(_filter.matches).toList(growable: false);

  /// 年份改变时显示在筛选按钮上的数量；默认只看去年时不算额外条件。
  int get archiveYearFilterCount {
    if (_archiveYears.isEmpty) {
      return 0;
    }
    if (_archiveYears.length == 1 &&
        _archiveYears.first == _defaultArchiveYear) {
      return 0;
    }
    return _archiveYears.length;
  }

  /// 当天放送的原始列表，未筛选；筛选面板的作品数按这份数据统计。
  List<DiscoverAnime> get rawDayItems =>
      _feed?.itemsOf(_weekday) ?? const <DiscoverAnime>[];

  /// 本季热门的原始榜单，未筛选。
  List<DiscoverAnime> get rawHot => _feed?.hot ?? const <DiscoverAnime>[];

  /// 当天放送，先按筛选条件过滤，收藏为「在看」的排在最前。
  List<DiscoverAnime> get dayItems =>
      _watchingFirst(rawDayItems.where(_filter.matches).toList());

  /// 本季热门，保持后端排序，只按筛选条件过滤。
  List<DiscoverAnime> get hotItems =>
      rawHot.where(_filter.matches).toList(growable: false);

  void setFilter(DiscoverFilter filter) {
    _filter = filter;
    notifyListeners();
  }

  List<DiscoverAnime> _watchingFirst(List<DiscoverAnime> items) {
    final watchingKeys = _feed?.watchingKeys ?? const <String>{};
    if (watchingKeys.isEmpty || items.length < 2) {
      return items;
    }
    final watching = <DiscoverAnime>[];
    final others = <DiscoverAnime>[];
    for (final anime in items) {
      if (watchingKeys.contains(anime.detailUrl)) {
        watching.add(anime);
      } else {
        others.add(anime);
      }
    }
    return <DiscoverAnime>[...watching, ...others];
  }

  Future<void> initialize() async {
    if (_feed == null) {
      _phase = DiscoverPhase.loading;
      notifyListeners();
    }
    _loadError = null;
    _updateError = null;
    try {
      final feed = await repository.loadAnime();
      _feed = feed;
      _phase = DiscoverPhase.ready;
      _showingCachedAnime = false;
    } catch (error) {
      if (_feed != null) {
        // 已经展示本地快照时，更新失败不能把页面变成错误页；
        // 用户仍能看上次的榜单，只是暂时没有新数据。
        _phase = DiscoverPhase.ready;
        _updateError = '$error';
      } else {
        _loadError = '$error';
        _phase = DiscoverPhase.failed;
      }
    }
    notifyListeners();
  }

  /// 用上一次的番剧快照先渲染首屏（放送表 + 本季热门同时可用）。
  ///
  /// 只在还没有后端数据时生效；调用方随后仍会执行 [initialize]，
  /// 新数据到达后原地替换，不会重建整页。
  Future<void> applyCachedAnime() async {
    if (_feed != null) {
      return;
    }
    final cached = await repository.loadCachedAnime();
    if (cached == null || _feed != null) {
      return;
    }
    _feed = cached;
    _phase = DiscoverPhase.ready;
    _showingCachedAnime = true;
    notifyListeners();
  }

  /// 影视页首次打开时先用快照占位，网络数据随后原地替换。
  Future<void> _applyCachedDrama() async {
    if (_dramaFeed != null) {
      return;
    }
    final cached = await repository.loadCachedDrama();
    if (cached == null || _dramaFeed != null) {
      return;
    }
    _dramaFeed = cached;
    _dramaError = null;
    notifyListeners();
  }

  /// 往季页首次打开或换年份时先用同一年份组合的快照占位。
  Future<void> _applyCachedArchive() async {
    if (_archiveFeed != null || _archiveYears.isEmpty) {
      return;
    }
    final requested = Set<int>.from(_archiveYears);
    final cached = await repository.loadCachedArchive(requested);
    if (cached == null || _archiveFeed != null) {
      return;
    }
    _archiveFeed = cached;
    _archiveError = null;
    notifyListeners();
  }

  Future<void> refresh() async {
    if (_refreshing) {
      return;
    }
    _refreshing = true;
    _actionError = null;
    notifyListeners();
    try {
      if (_contentType == DiscoverContentType.drama) {
        _dramaFeed = await repository.refreshDrama();
        _dramaLoadedFromNetwork = true;
        _dramaError = null;
      } else if (_section == DiscoverFeedSection.archive) {
        if (_archiveYears.isNotEmpty) {
          _archiveFeed = await repository.refreshArchive(
            _archiveYears,
            pages: _archivePages,
          );
          _archivePages = _archiveFeed?.pages ?? _archivePages;
          _archiveLoadedYears = Set<int>.from(_archiveYears);
          _archiveError = null;
        }
      } else {
        _feed = await repository.refreshAnime();
        _phase = DiscoverPhase.ready;
        _showingCachedAnime = false;
        _updateError = null;
      }
    } catch (error) {
      _actionError = '$error';
    } finally {
      _refreshing = false;
      notifyListeners();
    }
  }

  /// 切换一级内容类型。影视第一次切过去时才加载，避免拖慢番剧首屏。
  void switchContentType(DiscoverContentType type) {
    if (type == _contentType) {
      return;
    }
    _contentType = type;
    _actionError = null;
    notifyListeners();
  }

  /// 首次进入影视页时加载；已有数据或正在加载时直接返回。
  Future<void> ensureDramaLoaded() async {
    if (_dramaLoadedFromNetwork || _dramaLoading) {
      return;
    }
    // 先进加载态再读快照，避免读盘那几毫秒里闪一下空状态
    _dramaLoading = true;
    _dramaError = null;
    notifyListeners();
    if (_dramaFeed == null) {
      await _applyCachedDrama();
    }
    try {
      _dramaFeed = await repository.loadDrama();
      _dramaLoadedFromNetwork = true;
    } catch (error) {
      // 有快照时保留快照内容，只让后台更新失败；没有内容才显示错误页。
      if (_dramaFeed == null) {
        _dramaError = '$error';
      }
    } finally {
      _dramaLoading = false;
      notifyListeners();
    }
  }

  void switchDramaCategory(DramaCategory category) {
    if (category == _dramaCategory) {
      return;
    }
    _dramaCategory = category;
    notifyListeners();
  }

  void selectWeekday(int weekday) {
    if (weekday < 1 || weekday > 7 || weekday == _weekday) {
      return;
    }
    _weekday = weekday;
    notifyListeners();
  }

  void switchSection(DiscoverFeedSection section) {
    if (section == _section) {
      return;
    }
    _section = section;
    notifyListeners();
    if (section == DiscoverFeedSection.archive) {
      unawaited(ensureArchiveLoaded());
    }
  }

  /// 首次进入往季页时加载；已加载过相同年份时直接返回。
  Future<void> ensureArchiveLoaded() async {
    if (_archiveYears.isEmpty) {
      return;
    }
    if (_archiveFeed != null &&
        _archiveLoadedYears.length == _archiveYears.length &&
        _archiveLoadedYears.containsAll(_archiveYears)) {
      return;
    }
    await _loadArchive();
  }

  /// 切换某个年份的选中状态，重新合并所选年份。
  ///
  /// 年份一变，旧列表就不再对应当前选择，先清空再加载，避免短暂显示错误内容。
  void toggleArchiveYear(int year) {
    final next = <int>{..._archiveYears};
    if (!next.remove(year)) {
      next.add(year);
    }
    if (setEquals(next, _archiveYears)) {
      return;
    }
    _archiveYears = next;
    _archiveFeed = null;
    _archivePages = 0;
    _archiveLoadedYears = <int>{};
    _archiveError = null;
    notifyListeners();
    if (next.isNotEmpty) {
      unawaited(_loadArchive());
    }
  }

  /// 把年份恢复到默认的去年，供空状态和「清除筛选」使用。
  void resetArchiveYears() {
    final next = <int>{_defaultArchiveYear};
    if (setEquals(next, _archiveYears) && _archiveFeed != null) {
      return;
    }
    _archiveYears = next;
    _archiveFeed = null;
    _archivePages = 0;
    _archiveLoadedYears = <int>{};
    _archiveError = null;
    notifyListeners();
    unawaited(_loadArchive());
  }

  /// 「显示更多」：每个所选年份再多抓一页。
  ///
  /// 页数由后端返回的结果决定，前端不自己假设每页条数。
  void loadMoreArchive() {
    if (_archiveLoading || _archiveYears.isEmpty) {
      return;
    }
    final feed = _archiveFeed;
    if (feed == null || !feed.hasMore) {
      return;
    }
    final current = _archivePages > 0 ? _archivePages : feed.pages;
    unawaited(_loadArchive(pages: current + 1));
  }

  Future<void> _loadArchive({int? pages}) async {
    if (_archiveLoading || _archiveYears.isEmpty) {
      return;
    }
    final requested = Set<int>.from(_archiveYears);
    final requestedPages = pages ?? _archivePages;
    // 先进入加载态再读快照，避免缓存读取的几毫秒里页面闪一下“没有加载出来”
    _archiveLoading = true;
    _archiveError = null;
    notifyListeners();
    // 首次进入或换年份时先用快照占位，网络数据随后原地替换
    if (_archiveFeed == null && requestedPages == 0) {
      await _applyCachedArchive();
    }
    try {
      final feed = await repository.loadArchive(
        requested,
        pages: requestedPages,
      );
      _archiveFeed = feed;
      _archivePages = feed.pages;
      _archiveLoadedYears = requested;
    } catch (error) {
      // 有快照时保留快照内容，不让整页变成错误态
      if (_archiveFeed == null) {
        _archiveError = '$error';
      }
    } finally {
      _archiveLoading = false;
      notifyListeners();
      // 加载期间用户又改了年份：丢弃这次结果，按最新选择再拉一次
      if (!setEquals(requested, _archiveYears)) {
        unawaited(_loadArchive());
      }
    }
  }

  /// 清除全部筛选：标签清空，往季年份回到默认的去年。
  void clearFilters() {
    _filter = DiscoverFilter.empty;
    final resetYears = <int>{_defaultArchiveYear};
    final yearsChanged = !setEquals(resetYears, _archiveYears);
    _archiveYears = resetYears;
    if (yearsChanged) {
      _archiveFeed = null;
      _archivePages = 0;
      _archiveLoadedYears = <int>{};
      _archiveError = null;
    }
    notifyListeners();
    if (yearsChanged && _section == DiscoverFeedSection.archive) {
      unawaited(_loadArchive());
    }
  }

  void clearActionError() {
    if (_actionError == null) {
      return;
    }
    _actionError = null;
    notifyListeners();
  }

  /// 关掉“暂时无法更新”的提示；下次刷新成功会自动消失。
  void clearUpdateError() {
    if (_updateError == null) {
      return;
    }
    _updateError = null;
    notifyListeners();
  }
}
