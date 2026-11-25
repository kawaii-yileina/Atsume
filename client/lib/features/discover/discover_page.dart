import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/logging/app_logger.dart';
import '../../design/tokens.dart';
import '../catalog/model/work_models.dart';
import '../catalog/search_page.dart'
    show CatalogSearchCommand, catalogSearchRequestProvider;
import '../catalog/work_detail_page.dart';
import '../mine/model/mine_models.dart';
import '../shared/site_top_bar.dart';
import 'controller/discover_controller.dart';
import 'data/discover_cache.dart';
import 'data/discover_repository.dart';
import 'model/discover_filter.dart';
import 'model/discover_models.dart';
import 'widgets/discover_anime_card.dart';
import 'widgets/discover_continue_row.dart';
import 'widgets/discover_drama_card.dart';
import 'widgets/discover_filter_panel.dart';
import 'widgets/discover_week_strip.dart';

/// 发现页：番剧放送表、本季热门和继续观看。
///
/// 首屏直接是内容，不放口号和说明段落。放送表与本季热门分成两个页签，
/// 因为两者数量都很大，放在同一页会让后一块永远滚不到。
class DiscoverPage extends ConsumerStatefulWidget {
  const DiscoverPage({super.key, this.onNavigate});

  final ValueChanged<SiteSection>? onNavigate;

  @override
  ConsumerState<DiscoverPage> createState() => _DiscoverPageState();
}

class _DiscoverPageState extends ConsumerState<DiscoverPage> {
  late final DiscoverController _controller;
  final TextEditingController _searchController = TextEditingController();

  /// 热门首屏展示 24 部，剩余用「显示更多」按批展开，不做无限滚动。
  static const int _hotPageSize = 24;
  int _hotVisible = _hotPageSize;

  /// 影视最近更新同样按 24 条分批，避免一次铺满整页。
  static const int _dramaPageSize = 24;
  int _dramaVisible = _dramaPageSize;

  /// 筛选面板的开合由页面控制，点「完成」和再次点按钮都能关掉。
  final MenuController _filterMenu = MenuController();

  @override
  void initState() {
    super.initState();
    _controller = DiscoverController(
      repository: ref.read(discoverRepositoryProvider),
      initialContentType: ref.read(discoverInitialContentTypeProvider),
      initialSection: ref.read(discoverInitialSectionProvider),
    );
    // 先用上一次的热门榜单占住首屏，再去等后端数据；有缓存时页面不出现加载态。
    unawaited(_bootstrap());
    if (_controller.contentType == DiscoverContentType.drama) {
      unawaited(_controller.ensureDramaLoaded());
    } else if (_controller.section == DiscoverFeedSection.archive) {
      unawaited(_controller.ensureArchiveLoaded());
    }
  }

  Future<void> _bootstrap() async {
    // 旧版只缓存热门榜单，文件格式已不兼容；顺手删掉，避免白占空间。
    unawaited(ref.read(discoverCacheStoreProvider).removeLegacyHotSnapshot());
    // 先用本地快照占住首屏（放送表 + 本季热门），再去等后端数据；
    // 有缓存时页面不出现加载态，快照过期由页面底部的“数据更新于 …”说明。
    await _controller.applyCachedAnime();
    if (!mounted) {
      return;
    }
    final cached = _controller.feed;
    if (cached != null && _controller.showingCachedAnime) {
      AppLogger.instance.info(
        '发现页先显示本地快照：热门 ${cached.hot.length} 条，'
        '放送表 ${cached.week.length} 天，更新时间 ${cached.updatedAt}',
      );
    }
    await _controller.initialize();
  }

  @override
  void dispose() {
    _controller.dispose();
    _searchController.dispose();
    super.dispose();
  }

  /// 筛选条件变化后回到首批 24 部，避免结果变少时页面还停在一大段空白上。
  void _changeFilter(DiscoverFilter next) {
    setState(() {
      _hotVisible = _hotPageSize;
    });
    _controller.setFilter(next);
  }

  void _toggleTag(DiscoverTagGroup group, String tag) {
    _changeFilter(_controller.filter.toggled(group, tag));
  }

  void _clearFilter() {
    setState(() {
      _hotVisible = _hotPageSize;
    });
    _controller.clearFilters();
  }

  /// 切换番剧页签。往季番剧第一次切过去时才请求，避免拖慢首屏。
  void _switchSection(DiscoverFeedSection section) {
    setState(() {
      _hotVisible = _hotPageSize;
    });
    _controller.switchSection(section);
  }

  void _toggleArchiveYear(int year) {
    _controller.toggleArchiveYear(year);
  }

  /// 顶栏搜索交给索引页执行：切页并把关键词带过去，避免两个页面各搜一套。
  void _submitSearch(String keyword) {
    final trimmed = keyword.trim();
    if (trimmed.isEmpty) {
      return;
    }
    ref
        .read(catalogSearchRequestProvider.notifier)
        .request(CatalogSearchCommand.keyword(trimmed));
    _searchController.clear();
    widget.onNavigate?.call(SiteSection.catalog);
  }

  void _openAnime(DiscoverAnime anime) {
    Navigator.of(context).push<void>(
      MaterialPageRoute<void>(
        builder: (context) => WorkDetailPage(
          onNavigate: widget.onNavigate,
          item: WorkItem(
            contentType: 'anime',
            title: anime.title,
            originalTitle: anime.originalTitle,
            coverUrl: anime.coverUrl,
            sourceName: 'Bangumi',
            sourceUrl: anime.detailUrl,
            detailUrl: anime.detailUrl,
            attributes: <String, Object?>{
              'bangumiId': anime.bangumiId,
              if (anime.score > 0) 'score': anime.score,
            },
          ),
        ),
      ),
    );
  }

  /// 影视详情复用作品详情页：标题、封面、进度先带上，选集由现有脚本解析。
  void _openDrama(DiscoverDrama drama) {
    Navigator.of(context).push<void>(
      MaterialPageRoute<void>(
        builder: (context) => WorkDetailPage(
          onNavigate: widget.onNavigate,
          item: WorkItem(
            contentType: 'drama',
            title: drama.title,
            originalTitle: drama.originalTitle,
            coverUrl: drama.coverUrl,
            year: int.tryParse(drama.year),
            region: drama.area,
            latestUnit: drama.remarks,
            sourceName: '非凡资源',
            sourceUrl: 'https://cj.ffzyapi.com',
            detailUrl: drama.detailUrl,
            attributes: <String, Object?>{
              'remarks': drama.remarks,
              'typeName': drama.typeName,
            },
          ),
        ),
      ),
    );
  }

  /// 切换内容类型时把「显示更多」回到首批，并触发影视的懒加载。
  void _switchContentType(DiscoverContentType type) {
    setState(() {
      _dramaVisible = _dramaPageSize;
    });
    _controller.switchContentType(type);
    if (type == DiscoverContentType.drama) {
      unawaited(_controller.ensureDramaLoaded());
    }
  }

  void _switchDramaCategory(DramaCategory category) {
    setState(() {
      _dramaVisible = _dramaPageSize;
    });
    _controller.switchDramaCategory(category);
  }

  void _openProgress(ProgressEntry entry) {
    Navigator.of(context).push<void>(
      MaterialPageRoute<void>(
        builder: (context) => WorkDetailPage(
          onNavigate: widget.onNavigate,
          item: WorkItem(
            contentType: entry.contentType,
            title: entry.title,
            coverUrl: entry.coverUrl,
            sourceName: entry.sourceName,
            sourceUrl: entry.contentKey,
            detailUrl: entry.detailUrl.isNotEmpty
                ? entry.detailUrl
                : entry.contentKey,
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: Column(
        children: <Widget>[
          SiteTopBar(
            active: SiteSection.discover,
            onNavigate: widget.onNavigate,
            searchController: _searchController,
            onSearch: _submitSearch,
            searchHint: '搜索番剧、影视',
          ),
          Expanded(
            child: ListenableBuilder(
              listenable: _controller,
              builder: (context, _) => _buildBody(context),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildBody(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    final isDrama = _controller.contentType == DiscoverContentType.drama;
    final isArchive =
        !isDrama && _controller.section == DiscoverFeedSection.archive;
    if (isDrama) {
      if (_controller.dramaFeed == null && _controller.dramaLoading) {
        return const Center(child: CircularProgressIndicator(strokeWidth: 2));
      }
      if (_controller.dramaFeed == null && _controller.dramaError != null) {
        return _FullErrorState(
          message: _controller.dramaError!,
          onRetry: () => unawaited(_controller.ensureDramaLoaded()),
        );
      }
    } else {
      if (_controller.phase == DiscoverPhase.failed &&
          _controller.feed == null) {
        return _FullErrorState(
          message: _controller.loadError ?? '本地服务没有返回发现页数据。',
          onRetry: () => unawaited(_controller.initialize()),
        );
      }
    }

    final feed = _controller.feed;
    final dramaFeed = _controller.dramaFeed;
    final archiveFeed = _controller.archiveFeed;
    final updatedAt = isDrama
        ? (dramaFeed?.updatedAt ?? '')
        : isArchive
        ? (archiveFeed?.updatedAt ?? '')
        : (feed?.updatedAt ?? '');
    final error = isDrama
        ? dramaFeed?.error
        : isArchive
        ? archiveFeed?.error
        : feed?.error;
    final stale = isDrama
        ? (dramaFeed?.stale ?? false)
        : isArchive
        ? (archiveFeed?.stale ?? false)
        : (feed?.stale ?? false);
    return SingleChildScrollView(
      padding: const EdgeInsets.fromLTRB(40, 34, 40, 60),
      child: Align(
        alignment: Alignment.topCenter,
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 1400),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              _Header(
                contentType: _controller.contentType,
                onSelectContentType: _switchContentType,
                refreshing: _controller.refreshing,
                onRefresh: () => unawaited(_controller.refresh()),
              ),
              if (error != null) ...<Widget>[
                const SizedBox(height: 14),
                _Notice(
                  message: error,
                  actionLabel: '重试',
                  onAction: () => unawaited(_controller.refresh()),
                ),
              ] else if (stale) ...<Widget>[
                const SizedBox(height: 14),
                _Notice(message: '数据可能不是最新的，正在后台尝试更新。'),
              ],
              if (_controller.actionError != null) ...<Widget>[
                const SizedBox(height: 10),
                _Notice(
                  message: '刷新失败：${_controller.actionError}',
                  actionLabel: '知道了',
                  onAction: _controller.clearActionError,
                ),
              ],
              if (!isDrama &&
                  !isArchive &&
                  _controller.updateError != null) ...<Widget>[
                const SizedBox(height: 10),
                _Notice(
                  message: '暂时没能更新榜单，先显示上次的内容。',
                  actionLabel: '重试',
                  onAction: () => unawaited(_controller.initialize()),
                ),
              ],
              if (!isDrama &&
                  feed != null &&
                  feed.continueWatching.isNotEmpty) ...<Widget>[
                const SizedBox(height: 22),
                DiscoverContinueRow(
                  items: feed.continueWatching,
                  onOpen: _openProgress,
                ),
              ],
              const SizedBox(height: 24),
              if (isDrama)
                _DramaCategoryTabs(
                  category: _controller.dramaCategory,
                  counts: <DramaCategory, int>{
                    DramaCategory.all: dramaFeed?.items.length ?? 0,
                    DramaCategory.movie:
                        dramaFeed?.items.where((item) => item.isMovie).length ??
                        0,
                    DramaCategory.series:
                        dramaFeed?.items
                            .where((item) => !item.isMovie)
                            .length ??
                        0,
                  },
                  onSelect: _switchDramaCategory,
                )
              else
                Row(
                  crossAxisAlignment: CrossAxisAlignment.center,
                  children: <Widget>[
                    Expanded(
                      child: _SectionTabs(
                        section: _controller.section,
                        onSelect: _switchSection,
                      ),
                    ),
                    const SizedBox(width: 12),
                    _buildFilterButton(colors),
                  ],
                ),
              if (!isDrama &&
                  (_controller.filter.isNotEmpty ||
                      (isArchive &&
                          _controller.archiveYears.isNotEmpty))) ...<Widget>[
                const SizedBox(height: 10),
                _buildSelectedFilters(colors),
              ],
              const SizedBox(height: 16),
              if (isDrama)
                _buildDrama(context, colors)
              else if (_controller.section == DiscoverFeedSection.archive)
                _buildArchive(context, colors)
              else if (feed == null)
                const _DiscoverSkeleton()
              else if (_controller.section == DiscoverFeedSection.today)
                _buildToday(context, feed, colors)
              else
                _buildHot(context, feed, colors),
              if (isDrama || isArchive || feed != null) ...<Widget>[
                const SizedBox(height: 10),
                Text(
                  updatedAt.isEmpty
                      ? '还没有成功获取过数据。'
                      : '数据更新于 ${_prettyTime(updatedAt)}',
                  style: textTheme.labelSmall?.copyWith(
                    fontSize: 11,
                    color: colors.muted,
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }

  /// 筛选按钮：面板里的数字只统计当前页签的候选。
  Widget _buildFilterButton(NexusColors colors) {
    final filter = _controller.filter;
    final isArchive = _controller.section == DiscoverFeedSection.archive;
    final counts = _countsFor(_controller.section);
    final yearCount = isArchive ? _controller.archiveYearFilterCount : 0;
    final selectedCount = filter.selectedCount + yearCount;
    final active = selectedCount > 0;
    return MenuAnchor(
      controller: _filterMenu,
      alignmentOffset: const Offset(0, 6),
      style: MenuStyle(
        padding: const WidgetStatePropertyAll<EdgeInsetsGeometry>(
          EdgeInsets.zero,
        ),
        backgroundColor: WidgetStatePropertyAll<Color>(colors.panel),
        elevation: const WidgetStatePropertyAll<double>(10),
        shape: WidgetStatePropertyAll<OutlinedBorder>(
          RoundedRectangleBorder(
            borderRadius: NexusRadii.md,
            side: BorderSide(color: colors.hairline),
          ),
        ),
      ),
      menuChildren: <Widget>[
        DiscoverFilterPanel(
          filter: filter,
          counts: counts,
          yearOptions: isArchive
              ? _controller.archiveAvailableYears
              : const <int>[],
          selectedYears: isArchive ? _controller.archiveYears : const <int>{},
          onToggle: _toggleTag,
          onToggleYear: _toggleArchiveYear,
          onClear: _clearFilter,
          canClear: selectedCount > 0,
          onClose: _filterMenu.close,
        ),
      ],
      builder: (context, controller, child) {
        return OutlinedButton.icon(
          onPressed: () {
            if (controller.isOpen) {
              controller.close();
            } else {
              controller.open();
            }
          },
          icon: const Icon(Icons.tune, size: 17),
          label: Text(active ? '筛选 · $selectedCount' : '筛选'),
          style: OutlinedButton.styleFrom(
            foregroundColor: active ? colors.accent : colors.muted,
            side: BorderSide(
              color: active
                  ? colors.accent.withValues(alpha: 0.38)
                  : colors.hairline,
            ),
            minimumSize: const Size(0, 36),
            padding: const EdgeInsets.symmetric(horizontal: 15, vertical: 9),
            textStyle: const TextStyle(fontSize: 13),
          ),
        );
      },
    );
  }

  /// 已选条件以标签形式排在页签下方，每个都能单独移除。
  Widget _buildSelectedFilters(NexusColors colors) {
    final filter = _controller.filter;
    final children = <Widget>[];
    for (final group in DiscoverTagGroup.values) {
      final tags = filter.selectedOf(group).toList()..sort();
      for (final tag in tags) {
        children.add(
          _SelectedTagChip(
            key: ValueKey<String>('filter-selected-${group.name}-$tag'),
            groupLabel: group.label,
            tag: tag,
            onRemove: () {
              _changeFilter(filter.removed(group, tag));
            },
          ),
        );
      }
    }
    // 往季年份也当作条件展示，用户能一眼看到当前在看哪些年份
    if (_controller.section == DiscoverFeedSection.archive) {
      final years = _controller.archiveYears.toList()..sort();
      for (final year in years) {
        children.add(
          _SelectedTagChip(
            key: ValueKey<String>('filter-selected-year-$year'),
            groupLabel: '年份',
            tag: '$year',
            onRemove: () => _toggleArchiveYear(year),
          ),
        );
      }
    }
    if (_controller.filter.isNotEmpty ||
        (_controller.section == DiscoverFeedSection.archive &&
            _controller.archiveYearFilterCount > 0)) {
      children.add(
        TextButton(
          onPressed: _clearFilter,
          style: TextButton.styleFrom(
            foregroundColor: colors.muted,
            minimumSize: Size.zero,
            padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
            tapTargetSize: MaterialTapTargetSize.shrinkWrap,
          ),
          child: const Text('清除全部'),
        ),
      );
    }
    return Wrap(spacing: 8, runSpacing: 8, children: children);
  }

  /// 统计当前候选里每个标签的作品数，用于筛选面板。
  Map<DiscoverTagGroup, Map<String, int>> _countsFor(
    DiscoverFeedSection section,
  ) {
    final items = switch (section) {
      DiscoverFeedSection.today => _controller.rawDayItems,
      DiscoverFeedSection.hot => _controller.rawHot,
      DiscoverFeedSection.archive => _controller.rawArchiveItems,
    };
    final counts = <DiscoverTagGroup, Map<String, int>>{
      for (final group in DiscoverTagGroup.values) group: <String, int>{},
    };
    for (final anime in items) {
      _countTags(counts[DiscoverTagGroup.genre]!, anime.genres);
      _countTags(counts[DiscoverTagGroup.source]!, anime.sources);
      _countTags(counts[DiscoverTagGroup.region]!, anime.regions);
    }
    return counts;
  }

  void _countTags(Map<String, int> target, List<String> tags) {
    for (final tag in tags) {
      target[tag] = (target[tag] ?? 0) + 1;
    }
  }

  Widget _buildToday(
    BuildContext context,
    DiscoverFeed feed,
    NexusColors colors,
  ) {
    // 热门缓存先到时，放送表可能还没回来；不要误报“这一天没有番剧”。
    if (feed.week.isEmpty && _controller.showingCachedAnime) {
      if (_controller.updateError != null) {
        return _EmptyBlock(
          title: '暂时没拿到今日放送',
          message: '本季热门已经可以看，网络恢复后再刷新一次即可。',
          actionLabel: '看本季热门',
          onAction: () =>
              _controller.switchSection(DiscoverFeedSection.hot),
        );
      }
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            '正在更新今日放送',
            style: Theme.of(context).textTheme.titleSmall,
          ),
          const SizedBox(height: 7),
          Text(
            '本季热门已经显示，放送表还在加载，几秒后会自己出现。',
            style: Theme.of(context).textTheme.labelSmall?.copyWith(
              fontSize: 11.5,
              color: colors.muted,
            ),
          ),
          const SizedBox(height: 18),
          for (var index = 0; index < 3; index++) ...<Widget>[
            _SkeletonBar(width: 240, height: 12),
            const SizedBox(height: 10),
          ],
        ],
      );
    }
    final items = _controller.dayItems;
    final Widget content;
    if (items.isEmpty &&
        _controller.filter.isNotEmpty &&
        _controller.rawDayItems.isNotEmpty) {
      // 筛选后为空时，告诉用户这一周还有没有别的选择，而不是只丢一句“没有内容”
      final matchesThisWeek = feed.week.fold<int>(
        0,
        (sum, day) => sum + day.items.where(_controller.filter.matches).length,
      );
      final others = matchesThisWeek - items.length;
      content = _EmptyBlock(
        title: '这一天没有符合筛选的番剧',
        message: others > 0
            ? '本周还有 $others 部符合条件，可以换一天看看，或清除筛选。'
            : '这一周都没有符合这些条件的番。可以少选几个条件，或清除筛选。',
        actionLabel: '清除筛选',
        onAction: _clearFilter,
      );
    } else if (items.isEmpty) {
      content = _EmptyBlock(
        title: '这一天没有放送的番剧',
        message: '可以切到其它日期，或看看本季热门。',
        actionLabel: '看本季热门',
        onAction: () => _controller.switchSection(DiscoverFeedSection.hot),
      );
    } else {
      content = _AnimeGrid(
        items: items,
        isWatching: (anime) => feed.watchingKeys.contains(anime.detailUrl),
        onOpen: _openAnime,
      );
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        DiscoverWeekStrip(
          days: feed.week,
          selected: _controller.weekday,
          today: DateTime.now().weekday,
          onSelect: _controller.selectWeekday,
        ),
        const SizedBox(height: 18),
        content,
      ],
    );
  }

  Widget _buildHot(
    BuildContext context,
    DiscoverFeed feed,
    NexusColors colors,
  ) {
    final all = _controller.rawHot;
    if (all.isEmpty) {
      return _EmptyBlock(
        title: '还没有本季热门数据',
        message: '榜单需要先获取一次放送表；检查网络或代理后重试。',
        actionLabel: '重试',
        onAction: () => unawaited(_controller.refresh()),
      );
    }
    final ranked = _controller.hotItems;
    if (ranked.isEmpty) {
      return _EmptyBlock(
        title: '本季没有符合筛选的番剧',
        message: '可以少选几个条件，或清除筛选后看看全部。',
        actionLabel: '清除筛选',
        onAction: _clearFilter,
      );
    }
    final visible = ranked.take(_hotVisible).toList();
    final remaining = ranked.length - visible.length;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Text(
          '按评分与在追人数综合排序',
          style: Theme.of(context).textTheme.labelSmall
              ?.copyWith(fontSize: 11.5, color: colors.muted),
        ),
        const SizedBox(height: 14),
        _AnimeGrid(
          items: visible,
          isWatching: (anime) => feed.watchingKeys.contains(anime.detailUrl),
          onOpen: _openAnime,
        ),
        if (remaining > 0) ...<Widget>[
          const SizedBox(height: 22),
          Center(
            child: OutlinedButton(
              onPressed: () {
                setState(() {
                  _hotVisible += _hotPageSize;
                });
              },
              style: OutlinedButton.styleFrom(
                foregroundColor: colors.accent,
                side: BorderSide(color: colors.strong),
                padding: const EdgeInsets.symmetric(
                  horizontal: 18,
                  vertical: 9,
                ),
              ),
              child: Text('显示更多（还有 $remaining 部）'),
            ),
          ),
        ],
      ],
    );
  }

  Widget _buildArchive(BuildContext context, NexusColors colors) {
    final years = _controller.archiveYears;
    if (years.isEmpty) {
      return _EmptyBlock(
        title: '还没有选择年份',
        message: '往季番剧一次只加载选中的年份。打开筛选选择年份，或先看上一年。',
        actionLabel: '看 ${_controller.defaultArchiveYear}',
        onAction: _controller.resetArchiveYears,
      );
    }
    final feed = _controller.archiveFeed;
    if (feed == null) {
      if (_controller.archiveLoading) {
        return const Padding(
          padding: EdgeInsets.symmetric(vertical: 90),
          child: Center(child: CircularProgressIndicator(strokeWidth: 2)),
        );
      }
      return _EmptyBlock(
        title: '往季番剧没有加载出来',
        message: _controller.archiveError ?? '检查网络或代理后重试。',
        actionLabel: '重试',
        onAction: () => unawaited(_controller.ensureArchiveLoaded()),
      );
    }
    final items = _controller.archiveItems;
    if (items.isEmpty) {
      if (_controller.filter.isNotEmpty) {
        return _EmptyBlock(
          title: '这些年份里没有符合筛选的番剧',
          message: '可以少选几个题材或地区，或者清除筛选后看看全部。',
          actionLabel: '清除筛选',
          onAction: _clearFilter,
        );
      }
      return _EmptyBlock(
        title: '这些年份暂时没有可显示的番剧',
        message: '可能是接口没有返回数据，稍后再刷新试试。',
        actionLabel: '刷新',
        onAction: () => unawaited(_controller.refresh()),
      );
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Text(
          '按评分排序 · 已选 ${years.length} 个年份',
          style: Theme.of(context).textTheme.labelSmall
              ?.copyWith(fontSize: 11.5, color: colors.muted),
        ),
        const SizedBox(height: 14),
        _AnimeGrid(
          items: items,
          showYear: true,
          isWatching: (anime) =>
              _controller.feed?.watchingKeys.contains(anime.detailUrl) ?? false,
          onOpen: _openAnime,
        ),
        if (_controller.archiveHasMore) ...<Widget>[
          const SizedBox(height: 22),
          Center(
            child: OutlinedButton(
              onPressed: _controller.archiveLoading
                  ? null
                  : _controller.loadMoreArchive,
              style: OutlinedButton.styleFrom(
                foregroundColor: colors.accent,
                side: BorderSide(color: colors.strong),
                padding: const EdgeInsets.symmetric(
                  horizontal: 18,
                  vertical: 9,
                ),
              ),
              child: Text(_controller.archiveLoading ? '正在加载…' : '显示更多'),
            ),
          ),
        ],
      ],
    );
  }

  Widget _buildDrama(BuildContext context, NexusColors colors) {
    final feed = _controller.dramaFeed;
    if (feed == null) {
      return _EmptyBlock(
        title: '还没有最近的影视数据',
        message: '需要先连接非凡资源；检查网络或代理后重试。',
        actionLabel: '重试',
        onAction: () => unawaited(_controller.ensureDramaLoaded()),
      );
    }
    final items = _controller.dramaItems;
    if (items.isEmpty) {
      final filtered = _controller.dramaCategory != DramaCategory.all;
      return _EmptyBlock(
        title: filtered ? '这个分类下暂时没有内容' : '还没有最近的影视数据',
        message: filtered ? '可以切回「全部」看看其它电影和连续剧。' : '资源站最近没有返回影视条目，稍后再刷新试试。',
        actionLabel: filtered ? '看全部' : '刷新',
        onAction: filtered
            ? () => _switchDramaCategory(DramaCategory.all)
            : () => unawaited(_controller.refresh()),
      );
    }
    final visible = items.take(_dramaVisible).toList();
    final remaining = items.length - visible.length;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Text(
          '按上架时间排序',
          style: Theme.of(context).textTheme.labelSmall
              ?.copyWith(fontSize: 11.5, color: colors.muted),
        ),
        const SizedBox(height: 14),
        _DramaGrid(items: visible, onOpen: _openDrama),
        if (remaining > 0) ...<Widget>[
          const SizedBox(height: 22),
          Center(
            child: OutlinedButton(
              onPressed: () {
                setState(() {
                  _dramaVisible += _dramaPageSize;
                });
              },
              style: OutlinedButton.styleFrom(
                foregroundColor: colors.accent,
                side: BorderSide(color: colors.strong),
                padding: const EdgeInsets.symmetric(
                  horizontal: 18,
                  vertical: 9,
                ),
              ),
              child: Text('显示更多（还有 $remaining 部）'),
            ),
          ),
        ],
      ],
    );
  }

  String _prettyTime(String iso) {
    final parsed = DateTime.tryParse(iso);
    if (parsed == null) {
      return iso;
    }
    String two(int value) => value.toString().padLeft(2, '0');
    return '${parsed.month}-${two(parsed.day)} ${two(parsed.hour)}:${two(parsed.minute)}';
  }
}

class _SelectedTagChip extends StatelessWidget {
  const _SelectedTagChip({
    super.key,
    required this.groupLabel,
    required this.tag,
    required this.onRemove,
  });

  final String groupLabel;
  final String tag;
  final VoidCallback onRemove;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Semantics(
      label: '$groupLabel：$tag',
      child: Container(
        padding: const EdgeInsets.only(left: 10, right: 2),
        decoration: BoxDecoration(
          color: colors.accent.withValues(alpha: 0.08),
          borderRadius: NexusRadii.sm,
          border: Border.all(color: colors.accent.withValues(alpha: 0.22)),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            Text(
              tag,
              style: textTheme.labelMedium?.copyWith(
                fontSize: 11.5,
                color: colors.accent,
              ),
            ),
            const SizedBox(width: 2),
            Tooltip(
              message: '移除「$tag」',
              child: InkWell(
                onTap: onRemove,
                borderRadius: NexusRadii.sm,
                child: Padding(
                  padding: const EdgeInsets.all(4),
                  child: Icon(
                    Icons.close_rounded,
                    size: 13,
                    color: colors.accent,
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _Header extends StatelessWidget {
  const _Header({
    required this.contentType,
    required this.onSelectContentType,
    required this.refreshing,
    required this.onRefresh,
  });

  final DiscoverContentType contentType;
  final ValueChanged<DiscoverContentType> onSelectContentType;
  final bool refreshing;
  final VoidCallback onRefresh;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          crossAxisAlignment: CrossAxisAlignment.end,
          children: <Widget>[
            Expanded(
              child: Text(
                '发现',
                style: textTheme.displaySmall?.copyWith(
                  fontSize: 20,
                  height: 1.3,
                ),
              ),
            ),
            TextButton.icon(
              onPressed: refreshing ? null : onRefresh,
              icon: refreshing
                  ? const SizedBox(
                      width: 13,
                      height: 13,
                      child: CircularProgressIndicator(strokeWidth: 1.6),
                    )
                  : const Icon(Icons.refresh, size: 16),
              label: Text(refreshing ? '更新中' : '刷新'),
              style: TextButton.styleFrom(
                foregroundColor: colors.accent,
                padding: const EdgeInsets.symmetric(
                  horizontal: 10,
                  vertical: 8,
                ),
              ),
            ),
          ],
        ),
        const SizedBox(height: 8),
        _ContentTypeTabs(
          contentType: contentType,
          onSelect: onSelectContentType,
        ),
        const SizedBox(height: 8),
        Text(
          contentType == DiscoverContentType.anime
              ? '番剧 · 放送表、当季热门与往季番剧'
              : '影视 · 最近上架的电影与剧集',
          style: textTheme.labelSmall?.copyWith(
            fontSize: 11.5,
            color: colors.muted,
          ),
        ),
      ],
    );
  }
}

/// 一级内容类型切换：番剧 / 影视。
///
/// 用低透明度强调色胶囊表示选中，和页签保持同一套语义；
/// 不做巨大标题或图标，免得和下方的放送表/分类抢注意力。
class _ContentTypeTabs extends StatelessWidget {
  const _ContentTypeTabs({required this.contentType, required this.onSelect});

  final DiscoverContentType contentType;
  final ValueChanged<DiscoverContentType> onSelect;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      padding: const EdgeInsets.all(3),
      decoration: BoxDecoration(
        color: colors.ground,
        borderRadius: NexusRadii.pill,
        border: Border.all(color: colors.hairline),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          for (final type in DiscoverContentType.values)
            InkWell(
              key: ValueKey<String>('content-type-${type.name}'),
              onTap: () => onSelect(type),
              borderRadius: NexusRadii.pill,
              child: AnimatedContainer(
                duration: const Duration(milliseconds: 120),
                curve: Curves.easeOut,
                padding: const EdgeInsets.symmetric(
                  horizontal: 18,
                  vertical: 7,
                ),
                decoration: BoxDecoration(
                  color: type == contentType
                      ? colors.accent.withValues(alpha: 0.12)
                      : Colors.transparent,
                  borderRadius: NexusRadii.pill,
                ),
                child: Text(
                  type.label,
                  style: textTheme.labelMedium?.copyWith(
                    fontSize: 13,
                    fontWeight: type == contentType
                        ? FontWeight.w600
                        : FontWeight.w400,
                    color: type == contentType ? colors.accent : colors.muted,
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}

/// 影视分类：全部 / 电影 / 连续剧。
class _DramaCategoryTabs extends StatelessWidget {
  const _DramaCategoryTabs({
    required this.category,
    required this.counts,
    required this.onSelect,
  });

  final DramaCategory category;
  final Map<DramaCategory, int> counts;
  final ValueChanged<DramaCategory> onSelect;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Row(
      children: <Widget>[
        for (final item in DramaCategory.values) ...<Widget>[
          if (item != DramaCategory.values.first) const SizedBox(width: 6),
          InkWell(
            key: ValueKey<String>('drama-category-${item.name}'),
            onTap: () => onSelect(item),
            borderRadius: NexusRadii.md,
            child: Container(
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 7),
              decoration: BoxDecoration(
                color: item == category
                    ? colors.accent.withValues(alpha: 0.10)
                    : Colors.transparent,
                borderRadius: NexusRadii.md,
              ),
              child: Text.rich(
                TextSpan(
                  children: <InlineSpan>[
                    TextSpan(text: item.label),
                    TextSpan(
                      text: ' ${counts[item] ?? 0}',
                      style: TextStyle(
                        fontSize: 11,
                        color: item == category
                            ? colors.accent.withValues(alpha: 0.78)
                            : colors.muted.withValues(alpha: 0.85),
                      ),
                    ),
                  ],
                ),
                style: textTheme.labelMedium?.copyWith(
                  fontSize: 12.5,
                  color: item == category ? colors.accent : colors.muted,
                  fontWeight: item == category
                      ? FontWeight.w600
                      : FontWeight.w400,
                ),
              ),
            ),
          ),
        ],
      ],
    );
  }
}

class _SectionTabs extends StatelessWidget {
  const _SectionTabs({required this.section, required this.onSelect});

  final DiscoverFeedSection section;
  final ValueChanged<DiscoverFeedSection> onSelect;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Row(
      children: <Widget>[
        for (final item in DiscoverFeedSection.values) ...<Widget>[
          if (item != DiscoverFeedSection.values.first)
            const SizedBox(width: 6),
          InkWell(
            key: ValueKey<String>('feed-section-${item.name}'),
            onTap: () => onSelect(item),
            borderRadius: NexusRadii.md,
            child: Container(
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 7),
              decoration: BoxDecoration(
                color: item == section
                    ? colors.accent.withValues(alpha: 0.10)
                    : Colors.transparent,
                borderRadius: NexusRadii.md,
              ),
              child: Text(
                item.label,
                style: textTheme.labelMedium?.copyWith(
                  fontSize: 12.5,
                  color: item == section ? colors.accent : colors.muted,
                  fontWeight: item == section
                      ? FontWeight.w600
                      : FontWeight.w400,
                ),
              ),
            ),
          ),
        ],
      ],
    );
  }
}

/// 首次启动、还没有本地榜单时的占位。
///
/// 只有真正没有内容可展示时才出现；有本地快照时直接渲染榜单，不出现任何加载态。
/// 这里刻意不做循环动画：静态骨架 + 一句说明足以表达“正在准备”，也不会制造焦虑。
class _DiscoverSkeleton extends StatelessWidget {
  const _DiscoverSkeleton();

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Container(
              width: 14,
              height: 14,
              decoration: BoxDecoration(
                color: colors.accent.withValues(alpha: 0.18),
                borderRadius: BorderRadius.circular(4),
              ),
            ),
            const SizedBox(width: 10),
            Text('正在准备本季榜单', style: textTheme.titleSmall),
          ],
        ),
        const SizedBox(height: 7),
        Text(
          '第一次启动需要多等一会儿，之后就快了；下次会直接显示上次的榜单。',
          style: textTheme.labelSmall?.copyWith(
            fontSize: 11.5,
            color: colors.muted,
          ),
        ),
        const SizedBox(height: 20),
        LayoutBuilder(
          builder: (context, constraints) {
            final width = constraints.maxWidth;
            final columns = width >= 1240
                ? 7
                : width >= 1060
                ? 6
                : width >= 880
                ? 5
                : width >= 700
                ? 4
                : width >= 520
                ? 3
                : 2;
            const spacing = 20.0;
            final itemWidth = (width - spacing * (columns - 1)) / columns;
            return GridView.builder(
              shrinkWrap: true,
              physics: const NeverScrollableScrollPhysics(),
              padding: EdgeInsets.zero,
              itemCount: columns * 2,
              gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                crossAxisCount: columns,
                crossAxisSpacing: spacing,
                mainAxisSpacing: 24,
                mainAxisExtent: itemWidth * 1.5 + 106,
              ),
              itemBuilder: (context, index) {
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    AspectRatio(
                      aspectRatio: 2 / 3,
                      child: DecoratedBox(
                        decoration: BoxDecoration(
                          color: colors.panel,
                          borderRadius: NexusRadii.md,
                          border: Border.all(color: colors.hairline),
                        ),
                      ),
                    ),
                    const SizedBox(height: 12),
                    _SkeletonBar(width: itemWidth * 0.72),
                    const SizedBox(height: 8),
                    _SkeletonBar(width: itemWidth * 0.45, height: 9),
                  ],
                );
              },
            );
          },
        ),
      ],
    );
  }
}

/// 骨架里的一条占位文字。
class _SkeletonBar extends StatelessWidget {
  const _SkeletonBar({required this.width, this.height = 11});

  final double width;
  final double height;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    return Container(
      width: width,
      height: height,
      decoration: BoxDecoration(
        color: colors.panel,
        borderRadius: BorderRadius.circular(height / 2),
        border: Border.all(color: colors.hairline),
      ),
    );
  }
}

/// 自适应列数的番剧网格；列数按可用宽度决定，避免窄窗口挤成一条。
class _AnimeGrid extends StatelessWidget {
  const _AnimeGrid({
    required this.items,
    required this.isWatching,
    required this.onOpen,
    this.showYear = false,
  });

  final List<DiscoverAnime> items;
  final bool Function(DiscoverAnime anime) isWatching;
  final ValueChanged<DiscoverAnime> onOpen;

  /// 往季卡片在元信息前加年份；当季全是同一年，加了只是噪音。
  final bool showYear;

  @override
  Widget build(BuildContext context) {
    return LayoutBuilder(
      builder: (context, constraints) {
        final width = constraints.maxWidth;
        final columns = width >= 1240
            ? 7
            : width >= 1060
            ? 6
            : width >= 880
            ? 5
            : width >= 700
            ? 4
            : width >= 520
            ? 3
            : 2;
        const spacing = 20.0;
        final itemWidth = (width - spacing * (columns - 1)) / columns;
        return GridView.builder(
          shrinkWrap: true,
          physics: const NeverScrollableScrollPhysics(),
          padding: EdgeInsets.zero,
          itemCount: items.length,
          gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
            crossAxisCount: columns,
            crossAxisSpacing: spacing,
            mainAxisSpacing: 24,
            mainAxisExtent: itemWidth * 1.5 + 106,
          ),
          itemBuilder: (context, index) {
            final anime = items[index];
            return DiscoverAnimeCard(
              anime: anime,
              watching: isWatching(anime),
              showYear: showYear,
              onTap: () => onOpen(anime),
            );
          },
        );
      },
    );
  }
}

/// 自适应列数的影视网格，列数规则与番剧保持一致。
class _DramaGrid extends StatelessWidget {
  const _DramaGrid({required this.items, required this.onOpen});

  final List<DiscoverDrama> items;
  final ValueChanged<DiscoverDrama> onOpen;

  @override
  Widget build(BuildContext context) {
    return LayoutBuilder(
      builder: (context, constraints) {
        final width = constraints.maxWidth;
        final columns = width >= 1240
            ? 7
            : width >= 1060
            ? 6
            : width >= 880
            ? 5
            : width >= 700
            ? 4
            : width >= 520
            ? 3
            : 2;
        const spacing = 20.0;
        final itemWidth = (width - spacing * (columns - 1)) / columns;
        return GridView.builder(
          shrinkWrap: true,
          physics: const NeverScrollableScrollPhysics(),
          padding: EdgeInsets.zero,
          itemCount: items.length,
          gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
            crossAxisCount: columns,
            crossAxisSpacing: spacing,
            mainAxisSpacing: 24,
            // 标题两行 + 元信息一行 + 年份/地区与更新时间一行
            mainAxisExtent: itemWidth * 1.5 + 106,
          ),
          itemBuilder: (context, index) {
            final drama = items[index];
            return DiscoverDramaCard(drama: drama, onTap: () => onOpen(drama));
          },
        );
      },
    );
  }
}

class _Notice extends StatelessWidget {
  const _Notice({required this.message, this.actionLabel, this.onAction});

  final String message;
  final String? actionLabel;
  final VoidCallback? onAction;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      width: double.infinity,
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 11),
      decoration: BoxDecoration(
        color: colors.panel,
        borderRadius: NexusRadii.md,
        border: Border.all(color: colors.hairline),
      ),
      child: Row(
        children: <Widget>[
          Icon(Icons.info_outline, size: 16, color: colors.muted),
          const SizedBox(width: 10),
          Expanded(
            child: Text(
              message,
              style: textTheme.bodySmall?.copyWith(
                fontSize: 12,
                color: colors.ink,
              ),
            ),
          ),
          if (actionLabel != null && onAction != null) ...<Widget>[
            const SizedBox(width: 12),
            TextButton(
              onPressed: onAction,
              style: TextButton.styleFrom(
                foregroundColor: colors.accent,
                minimumSize: Size.zero,
                padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
                tapTargetSize: MaterialTapTargetSize.shrinkWrap,
              ),
              child: Text(actionLabel!),
            ),
          ],
        ],
      ),
    );
  }
}

class _EmptyBlock extends StatelessWidget {
  const _EmptyBlock({
    required this.title,
    required this.message,
    required this.actionLabel,
    required this.onAction,
  });

  final String title;
  final String message;
  final String actionLabel;
  final VoidCallback onAction;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      width: double.infinity,
      padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 30),
      decoration: BoxDecoration(
        borderRadius: NexusRadii.lg,
        border: Border.all(color: colors.hairline),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(title, style: textTheme.titleMedium?.copyWith(fontSize: 14)),
          const SizedBox(height: 6),
          Text(
            message,
            style: textTheme.bodySmall?.copyWith(
              fontSize: 12,
              color: colors.muted,
            ),
          ),
          const SizedBox(height: 14),
          OutlinedButton(
            onPressed: onAction,
            style: OutlinedButton.styleFrom(
              foregroundColor: colors.accent,
              side: BorderSide(color: colors.strong),
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
            ),
            child: Text(actionLabel),
          ),
        ],
      ),
    );
  }
}

class _FullErrorState extends StatelessWidget {
  const _FullErrorState({required this.message, required this.onRetry});

  final String message;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Center(
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 420),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            Icon(Icons.cloud_off_outlined, size: 26, color: colors.muted),
            const SizedBox(height: 14),
            Text(
              '发现页没有加载出来',
              style: textTheme.titleMedium?.copyWith(fontSize: 15),
            ),
            const SizedBox(height: 6),
            Text(
              message,
              textAlign: TextAlign.center,
              style: textTheme.bodySmall?.copyWith(
                fontSize: 12,
                color: colors.muted,
              ),
            ),
            const SizedBox(height: 16),
            OutlinedButton(
              onPressed: onRetry,
              style: OutlinedButton.styleFrom(
                foregroundColor: colors.accent,
                side: BorderSide(color: colors.strong),
              ),
              child: const Text('重试'),
            ),
          ],
        ),
      ),
    );
  }
}
