import 'dart:async';
import 'dart:ui' as ui;

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/image/nexus_image.dart';
import '../../core/platform/external_links.dart';
import '../../design/tokens.dart';
import '../favorites/widgets/favorite_menu_button.dart';
import '../player/theater_page.dart';
import '../shared/brand_header.dart';
import '../shared/site_top_bar.dart';
import 'controller/work_detail_controller.dart';
import 'data/catalog_repository.dart';
import 'data/work_detail_cache.dart';
import 'model/work_models.dart';
import 'playback_session_builder.dart';
import 'search_page.dart'
    show CatalogSearchCommand, catalogSearchRequestProvider;
import 'widgets/catalog_states.dart';
import 'widgets/source_picker_dialog.dart';
import 'widgets/verification_dialog.dart';

/// 作品详情：概览、Bangumi 评分分布、吐槽与角色。
///
/// 打开详情不探测来源；点「开始播放」后弹窗才会自动流式探测，
/// 用户在弹窗里点某一集才进入放映。
class WorkDetailPage extends ConsumerStatefulWidget {
  const WorkDetailPage({super.key, required this.item, this.onNavigate});

  final WorkItem item;

  /// 工作区导航回调；点击标签时用于切回索引页执行搜索。
  final ValueChanged<SiteSection>? onNavigate;

  @override
  ConsumerState<WorkDetailPage> createState() => _WorkDetailPageState();
}

/// 详情页页签。角色是用户确认要做的第三块，其余内容等有可靠数据再补。
enum _DetailTab { overview, comments, characters }

class _WorkDetailPageState extends ConsumerState<WorkDetailPage> {
  late final CatalogRepository _repository;
  late final WorkDetailController _controller;
  final ScrollController _scrollController = ScrollController();
  _DetailTab _tab = _DetailTab.overview;

  @override
  void initState() {
    super.initState();
    _repository = ref.read(catalogRepositoryProvider);
    _controller = WorkDetailController(
      repository: _repository,
      item: widget.item,
      cache: ref.read(workDetailCacheStoreProvider),
    );
    _scrollController.addListener(_onScroll);
    unawaited(_controller.load());
  }

  @override
  void dispose() {
    _scrollController.removeListener(_onScroll);
    _scrollController.dispose();
    _controller.dispose();
    super.dispose();
  }

  /// 滚到接近底部时自动取下一页吐槽；加载中和没有更多时控制器会直接返回。
  void _onScroll() {
    if (_tab != _DetailTab.comments ||
        !_scrollController.hasClients ||
        _controller.commentsLoading ||
        !_controller.commentsHasMore) {
      return;
    }
    if (_scrollController.position.extentAfter < 420) {
      unawaited(_controller.loadComments());
    }
  }

  void _switchTab(_DetailTab tab) {
    if (_tab == tab) {
      return;
    }
    setState(() => _tab = tab);
    if (tab == _DetailTab.comments &&
        !_controller.commentsLoaded &&
        !_controller.commentsLoading) {
      unawaited(_controller.loadComments(reset: true));
    }
    if (tab == _DetailTab.characters &&
        !_controller.charactersLoaded &&
        !_controller.charactersLoading) {
      unawaited(_controller.loadCharacters());
    }
    // 切换页签回到顶部，避免停在上一页的滚动位置看起来像内容丢失。
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted && _scrollController.hasClients) {
        _scrollController.jumpTo(0);
      }
    });
  }

  /// 点标签后回到索引页，按标签筛选番剧。
  ///
  /// 详情页是压在站点工作区之上的独立路由：先登记标签指令，再让工作区切到索引页，
  /// 最后关掉详情页。索引页监听同一个指令，不需要在这里复制搜索逻辑。
  void _searchTag(String tag) {
    final keyword = tag.trim();
    if (keyword.isEmpty) {
      return;
    }
    ref
        .read(catalogSearchRequestProvider.notifier)
        .request(CatalogSearchCommand.tag(keyword));
    widget.onNavigate?.call(SiteSection.catalog);
    Navigator.of(context).pop();
  }

  Future<void> _startPlaying() async {
    final detail = _controller.detail;
    if (detail == null) {
      return;
    }
    if (detail.summary.type == WorkType.novel ||
        detail.summary.type == WorkType.comic) {
      await _openChapters(detail);
      return;
    }
    final selection = await showDialog<SourceSelection>(
      context: context,
      barrierColor: const Color(0x66000000),
      builder: (context) => SourcePickerDialog(
        controller: _controller,
        title: detail.summary.title,
      ),
    );
    if (selection == null || !mounted) {
      return;
    }
    try {
      final summary = detail.summary;
      final progressKey = summary.sourceUrl.isNotEmpty
          ? summary.sourceUrl
          : summary.detailUrl;
      final session = buildPlaybackSession(
        seriesTitle: summary.title,
        type: summary.type,
        source: selection.source,
        repository: _repository,
        initialEpisodeIndex: selection.episodeIndex,
        contentKey: progressKey,
        coverUrl: summary.coverUrl.isNotEmpty
            ? summary.coverUrl
            : widget.item.coverUrl,
        detailUrl: summary.detailUrl,
        sourceName: summary.sourceName,
        bangumiId: detail.animeMeta?.bangumiId ?? 0,
        airDate: detail.animeMeta?.airDate ?? '',
        onVerificationRequired: _verifySource,
      );
      await Navigator.of(context).push<void>(
        MaterialPageRoute<void>(
          builder: (context) => TheaterPage(session: session),
        ),
      );
    } on CatalogException catch (error) {
      await _showPlaybackError(
        error.detail == null
            ? error.message
            : '${error.message}\n\n${error.detail}',
      );
    } catch (error) {
      await _showPlaybackError('准备播放会话时出错：$error');
    }
  }

  /// 小说和漫画没有视频播放链路，先把目录交给用户，章节在系统浏览器打开。
  Future<void> _openChapters(WorkDetail detail) async {
    await showDialog<void>(
      context: context,
      barrierColor: const Color(0x66000000),
      builder: (context) => _ChapterDialog(detail: detail),
    );
  }

  /// 详情页本身被验证挡住时，先打开可见浏览器；完成后重新加载详情。
  Future<void> _verifyDetail() async {
    final verified = await _verifySource(
      widget.item.sourceName,
      widget.item.detailUrl,
    );
    if (verified && mounted) {
      await _controller.load();
    }
  }

  /// 播放过程中解析剧集地址遇到验证时，复用同一个可见浏览器验证流程。
  Future<bool> _verifySource(String source, String url) async {
    if (!mounted) {
      return false;
    }
    final verified = await showDialog<bool>(
      context: context,
      barrierDismissible: false,
      barrierColor: const Color(0x66000000),
      builder: (context) => VerificationDialog(
        controller: _controller,
        source: source,
        url: url,
        sourceLabel: source.isEmpty ? '当前来源' : source,
      ),
    );
    return verified == true;
  }

  Future<void> _showPlaybackError(String message) async {
    if (!mounted) {
      return;
    }
    await showDialog<void>(
      context: context,
      builder: (context) => AlertDialog(
        backgroundColor: Theme.of(context).extension<NexusColors>()!.panel,
        shape: const RoundedRectangleBorder(borderRadius: NexusRadii.lg),
        title: const Text('无法开始播放'),
        content: Text(message),
        actions: <Widget>[
          TextButton(
            onPressed: () => Navigator.of(context).pop(),
            child: const Text('知道了'),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;

    return Scaffold(
      backgroundColor: colors.ground,
      body: Column(
        children: <Widget>[
          _DetailTopBar(onBack: () => Navigator.of(context).pop()),
          Expanded(
            child: ListenableBuilder(
              listenable: _controller,
              builder: (context, _) {
                if (_controller.phase == DetailPhase.loading) {
                  return const Center(
                    child: Padding(
                      padding: EdgeInsets.all(48),
                      child: Text('正在加载作品详情…'),
                    ),
                  );
                }
                if (_controller.phase == DetailPhase.failed) {
                  return Center(
                    child: ConstrainedBox(
                      constraints: const BoxConstraints(maxWidth: 520),
                      child: CatalogMessageState(
                        title: _controller.error ?? '作品详情加载失败',
                        message: _controller.errorDetail ?? '可以重试，或返回索引换一部作品。',
                        actions: <Widget>[
                          if (_controller.errorRequiresVerification)
                            CatalogAction(
                              label: '去验证',
                              primary: true,
                              onPressed: () => unawaited(_verifyDetail()),
                            ),
                          CatalogAction(
                            label: '重试',
                            primary: !_controller.errorRequiresVerification,
                            onPressed: () => unawaited(_controller.load()),
                          ),
                          CatalogAction(
                            label: '返回索引',
                            onPressed: () => Navigator.of(context).pop(),
                          ),
                        ],
                      ),
                    ),
                  );
                }
                final detail = _controller.detail!;
                final reading =
                    detail.summary.type == WorkType.novel ||
                    detail.summary.type == WorkType.comic;
                final hasBangumi = detail.animeMeta != null;
                final currentTab = hasBangumi ? _tab : _DetailTab.overview;
                return Stack(
                  children: <Widget>[
                    CustomScrollView(
                      controller: _scrollController,
                      slivers: <Widget>[
                        SliverToBoxAdapter(
                          child: _centered(
                            _DetailHero(
                              detail: detail,
                              item: widget.item,
                              imageProxyUrl: _repository.imageProxyUrl,
                            ),
                            padding: const EdgeInsets.fromLTRB(40, 34, 40, 26),
                          ),
                        ),
                        if (_controller.showingCachedDetail &&
                            (_controller.detailUpdateError != null ||
                                _controller.isCachedDetailStale))
                          SliverToBoxAdapter(
                            child: _centered(
                              _DetailCacheNotice(
                                cachedAt: _controller.cachedAt,
                                error: _controller.detailUpdateError,
                                onRetry: () => unawaited(_controller.load()),
                              ),
                              padding: const EdgeInsets.fromLTRB(40, 0, 40, 12),
                              maxWidth: 920,
                            ),
                          ),
                        // 没有 Bangumi 条目时不做假页签，直接展示数据源提供的简介。
                        if (hasBangumi)
                          SliverPersistentHeader(
                            pinned: true,
                            delegate: _TabBarHeaderDelegate(
                              colors: colors,
                              child: _DetailTabBar(
                                active: currentTab,
                                colors: colors,
                                onSelected: _switchTab,
                              ),
                            ),
                          ),
                        ..._contentSlivers(context, detail, currentTab),
                        const SliverToBoxAdapter(child: SizedBox(height: 96)),
                      ],
                    ),
                    Positioned(
                      right: 40,
                      bottom: 32,
                      child: _StartPlayButton(
                        onPressed: _startPlaying,
                        label: reading ? '查看目录' : '开始播放',
                        icon: reading
                            ? Icons.menu_book_outlined
                            : Icons.play_arrow,
                      ),
                    ),
                  ],
                );
              },
            ),
          ),
        ],
      ),
    );
  }

  List<Widget> _contentSlivers(
    BuildContext context,
    WorkDetail detail,
    _DetailTab tab,
  ) {
    return switch (tab) {
      _DetailTab.overview => <Widget>[
        SliverToBoxAdapter(
          child: _centered(
            _OverviewTab(
              detail: detail,
              item: widget.item,
              onTagSelected: _searchTag,
            ),
            padding: const EdgeInsets.fromLTRB(40, 28, 40, 24),
            maxWidth: 920,
          ),
        ),
      ],
      _DetailTab.comments => _commentSlivers(context),
      _DetailTab.characters => _characterSlivers(context),
    };
  }

  List<Widget> _commentSlivers(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final comments = _controller.comments;

    if (comments.isEmpty) {
      if (_controller.commentsLoading) {
        return <Widget>[
          const SliverToBoxAdapter(
            child: Padding(
              padding: EdgeInsets.symmetric(vertical: 72),
              child: Center(child: CircularProgressIndicator(strokeWidth: 2)),
            ),
          ),
        ];
      }
      if (_controller.commentsError != null) {
        return <Widget>[
          SliverToBoxAdapter(
            child: _centered(
              _InlineState(
                title: '吐槽没有加载出来',
                message: _controller.commentsError!,
                actionLabel: '重试',
                onAction: () =>
                    unawaited(_controller.loadComments(reset: true)),
              ),
              padding: const EdgeInsets.fromLTRB(40, 56, 40, 24),
              maxWidth: 920,
            ),
          ),
        ];
      }
      return <Widget>[
        SliverToBoxAdapter(
          child: _centered(
            _InlineState(
              title: '还没有人写吐槽',
              message: '这部作品暂时没有公开短评，可以先看简介或角色。',
              actionLabel: '看简介',
              onAction: () => _switchTab(_DetailTab.overview),
            ),
            padding: const EdgeInsets.fromLTRB(40, 56, 40, 24),
            maxWidth: 920,
          ),
        ),
      ];
    }

    return <Widget>[
      SliverToBoxAdapter(
        child: _centered(
          Row(
            crossAxisAlignment: CrossAxisAlignment.end,
            children: <Widget>[
              Text('吐槽', style: textTheme.labelSmall),
              const SizedBox(width: 10),
              Text(
                '共 ${_controller.commentTotal} 条',
                style: textTheme.bodySmall?.copyWith(
                  fontSize: 12,
                  color: colors.muted,
                ),
              ),
            ],
          ),
          padding: const EdgeInsets.fromLTRB(40, 26, 40, 6),
          maxWidth: 920,
        ),
      ),
      SliverList.builder(
        itemCount: comments.length,
        itemBuilder: (context, index) => _centered(
          _CommentRow(
            comment: comments[index],
            imageProxyUrl: _repository.imageProxyUrl,
          ),
          padding: const EdgeInsets.symmetric(horizontal: 40),
          maxWidth: 920,
        ),
      ),
      SliverToBoxAdapter(
        child: _centered(
          _CommentFooter(
            loading: _controller.commentsLoading,
            error: _controller.commentsError,
            hasMore: _controller.commentsHasMore,
            onRetry: () => unawaited(_controller.loadComments()),
          ),
          padding: const EdgeInsets.fromLTRB(40, 14, 40, 24),
          maxWidth: 920,
        ),
      ),
    ];
  }

  List<Widget> _characterSlivers(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final characters = _controller.characters;

    if (characters.isEmpty) {
      if (_controller.charactersLoading) {
        return <Widget>[
          const SliverToBoxAdapter(
            child: Padding(
              padding: EdgeInsets.symmetric(vertical: 72),
              child: Center(child: CircularProgressIndicator(strokeWidth: 2)),
            ),
          ),
        ];
      }
      if (_controller.charactersError != null) {
        return <Widget>[
          SliverToBoxAdapter(
            child: _centered(
              _InlineState(
                title: '角色列表没有加载出来',
                message: _controller.charactersError!,
                actionLabel: '重试',
                onAction: () => unawaited(_controller.loadCharacters()),
              ),
              padding: const EdgeInsets.fromLTRB(40, 56, 40, 24),
            ),
          ),
        ];
      }
      return <Widget>[
        SliverToBoxAdapter(
          child: _centered(
            _InlineState(
              title: '没有角色资料',
              message: '这部作品在 Bangumi 还没有角色表，可以先看简介。',
              actionLabel: '看简介',
              onAction: () => _switchTab(_DetailTab.overview),
            ),
            padding: const EdgeInsets.fromLTRB(40, 56, 40, 24),
          ),
        ),
      ];
    }

    return <Widget>[
      SliverToBoxAdapter(
        child: _centered(
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Row(
                crossAxisAlignment: CrossAxisAlignment.end,
                children: <Widget>[
                  Text('角色', style: textTheme.labelSmall),
                  const SizedBox(width: 10),
                  Text(
                    '共 ${characters.length} 位',
                    style: textTheme.bodySmall?.copyWith(
                      fontSize: 12,
                      color: colors.muted,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 8),
              Text(
                '点角色卡在系统浏览器打开 Bangumi 角色页。',
                style: textTheme.bodySmall?.copyWith(
                  fontSize: 11.5,
                  color: colors.muted,
                ),
              ),
              const SizedBox(height: 20),
              Wrap(
                spacing: 12,
                runSpacing: 12,
                children: <Widget>[
                  for (final character in characters)
                    _CharacterCard(
                      character: character,
                      imageProxyUrl: _repository.imageProxyUrl,
                    ),
                ],
              ),
            ],
          ),
          padding: const EdgeInsets.fromLTRB(40, 26, 40, 24),
        ),
      ),
    ];
  }
}

/// 内容区统一最大宽度，和导航、索引页保持同一条视觉中线。
Widget _centered(
  Widget child, {
  required EdgeInsets padding,
  double maxWidth = 1120,
}) {
  return Padding(
    padding: padding,
    child: Center(
      child: ConstrainedBox(
        constraints: BoxConstraints(maxWidth: maxWidth),
        child: SizedBox(width: double.infinity, child: child),
      ),
    ),
  );
}

class _StartPlayButton extends StatelessWidget {
  const _StartPlayButton({
    required this.onPressed,
    required this.label,
    required this.icon,
  });

  final VoidCallback onPressed;
  final String label;
  final IconData icon;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return OutlinedButton.icon(
      onPressed: onPressed,
      icon: Icon(icon, size: 20, color: colors.onAccent),
      label: Text(
        label,
        style: textTheme.labelLarge?.copyWith(
          fontSize: 13.5,
          color: colors.onAccent,
        ),
      ),
      style: OutlinedButton.styleFrom(
        backgroundColor: colors.accent,
        foregroundColor: colors.onAccent,
        side: BorderSide(color: colors.accent),
        shape: const RoundedRectangleBorder(borderRadius: NexusRadii.md),
        padding: const EdgeInsets.symmetric(horizontal: 22, vertical: 16),
        minimumSize: Size.zero,
        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
      ),
    );
  }
}

/// 详情快照提示：只在显示旧内容、且可能已过期或更新失败时出现。
///
/// 源站随时可能加新集，所以这里不承诺“已是最新”，只说明当前内容的更新时间。
class _DetailCacheNotice extends StatelessWidget {
  const _DetailCacheNotice({
    required this.cachedAt,
    required this.error,
    required this.onRetry,
  });

  final DateTime? cachedAt;
  final String? error;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final failed = error != null;
    final time = _formatCachedAt(cachedAt);
    return Container(
      padding: const EdgeInsets.fromLTRB(14, 10, 12, 10),
      decoration: BoxDecoration(
        color: colors.panel,
        borderRadius: NexusRadii.md,
        border: Border.all(color: colors.hairline),
      ),
      child: Row(
        children: <Widget>[
          Icon(
            failed ? Icons.cloud_off_outlined : Icons.autorenew,
            size: 16,
            color: colors.muted,
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Text(
              failed
                  ? '暂时没能获取最新剧集，先显示$time的内容。'
                  : '正在获取最新剧集，先显示$time的内容。',
              style: textTheme.labelSmall?.copyWith(color: colors.muted),
            ),
          ),
          if (failed)
            TextButton(
              onPressed: onRetry,
              style: TextButton.styleFrom(
                padding: const EdgeInsets.symmetric(horizontal: 10),
                minimumSize: const Size(0, 30),
              ),
              child: const Text('重试'),
            ),
        ],
      ),
    );
  }

  /// 只显示到分钟；同一天写“今天”，避免每次都要自己换算日期。
  String _formatCachedAt(DateTime? value) {
    if (value == null) {
      return '上次';
    }
    final local = value.toLocal();
    final now = DateTime.now();
    String two(int number) => number.toString().padLeft(2, '0');
    final clock = '${two(local.hour)}:${two(local.minute)}';
    if (local.year == now.year &&
        local.month == now.month &&
        local.day == now.day) {
      return '今天 $clock';
    }
    return '${two(local.month)}-${two(local.day)} $clock';
  }
}

class _DetailTopBar extends StatelessWidget {
  const _DetailTopBar({required this.onBack});

  final VoidCallback onBack;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      height: 66,
      padding: const EdgeInsets.symmetric(horizontal: 40),
      decoration: BoxDecoration(
        color: colors.panel,
        border: Border(bottom: BorderSide(color: colors.strong)),
      ),
      child: Row(
        children: <Widget>[
          IconButton(
            onPressed: onBack,
            tooltip: '返回索引',
            icon: Icon(Icons.arrow_back, size: 20, color: colors.ink),
            padding: EdgeInsets.zero,
            constraints: const BoxConstraints.tightFor(width: 34, height: 34),
            style: IconButton.styleFrom(
              shape: const RoundedRectangleBorder(borderRadius: NexusRadii.sm),
            ),
          ),
          const SizedBox(width: 18),
          const SizedBox(width: 320, child: BrandHeader()),
          const Spacer(),
          Text('作品详情', style: textTheme.labelSmall),
        ],
      ),
    );
  }
}

/// 首屏：封面、标题、评分与评分分布。
class _DetailHero extends StatelessWidget {
  const _DetailHero({
    required this.detail,
    required this.item,
    required this.imageProxyUrl,
  });

  final WorkDetail detail;
  final WorkItem item;
  final String Function(String) imageProxyUrl;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final summary = detail.summary;
    final meta = detail.animeMeta;

    final cover = meta?.coverUrl.isNotEmpty == true
        ? meta!.coverUrl
        : (summary.coverUrl.isNotEmpty ? summary.coverUrl : item.coverUrl);
    // 收藏存原始封面地址，展示走本地图片代理，避免动态端口被写进收藏记录。
    final displayCover = imageProxyUrl(cover);

    final year =
        summary.year ??
        (meta?.airDate.isNotEmpty == true && meta!.airDate.length >= 4
            ? int.tryParse(meta.airDate.substring(0, 4))
            : null);
    final units = summary.totalUnits ?? meta?.totalEpisodes;
    final unitSuffix = switch (summary.type) {
      WorkType.novel => '章',
      WorkType.comic => '话',
      _ => '集',
    };
    final metaParts = <String>[
      summary.type.label,
      if (year != null) '$year',
      if (summary.region.isNotEmpty) summary.region,
      if (summary.statusText.isNotEmpty) summary.statusText,
      if (units != null && units > 0) '$units $unitSuffix',
    ];

    final title = summary.title.isNotEmpty ? summary.title : item.title;
    final original = summary.originalTitle.isNotEmpty
        ? summary.originalTitle
        : (meta != null && meta.name.isNotEmpty
              ? meta.name
              : item.originalTitle);
    // 与后端 FavoriteKeyUtils 对齐：优先来源页地址，没有再退回详情地址。
    final favoriteKey = summary.sourceUrl.isNotEmpty
        ? summary.sourceUrl
        : (summary.detailUrl.isNotEmpty ? summary.detailUrl : item.detailUrl);

    final favorite = favoriteKey.isEmpty
        ? null
        : FavoriteMenuButton(
            contentType: summary.type.value,
            contentKey: favoriteKey,
            source: summary.sourceName.isNotEmpty
                ? summary.sourceName
                : item.sourceName,
            title: title,
            coverUrl: cover,
            detailUrl: favoriteKey,
            tags: meta?.tags ?? const <String>[],
          );

    return LayoutBuilder(
      builder: (context, constraints) {
        final wide = constraints.maxWidth >= 900;
        final posterWidth = wide ? 220.0 : 176.0;
        final posterHeight = posterWidth * 310 / 220;

        final posterBlock = SizedBox(
          width: posterWidth + 28,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              _PosterWithAura(
                url: displayCover,
                label: summary.type.label,
                width: posterWidth,
                height: posterHeight,
              ),
              if (favorite != null) ...<Widget>[
                const SizedBox(height: 14),
                Align(alignment: Alignment.centerLeft, child: favorite),
              ],
            ],
          ),
        );

        final infoBlock = Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Text(
              title.isEmpty ? '未命名作品' : title,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: textTheme.displaySmall?.copyWith(fontSize: wide ? 27 : 23),
            ),
            if (original.isNotEmpty && original != title) ...<Widget>[
              const SizedBox(height: 6),
              Text(
                original,
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: textTheme.bodyMedium?.copyWith(
                  fontSize: 13,
                  color: colors.muted,
                ),
              ),
            ],
            if (metaParts.isNotEmpty) ...<Widget>[
              const SizedBox(height: 14),
              Wrap(
                spacing: 12,
                runSpacing: 6,
                children: <Widget>[
                  for (final part in metaParts)
                    Text(
                      part,
                      style: textTheme.labelMedium?.copyWith(
                        fontSize: 11.5,
                        color: colors.muted,
                      ),
                    ),
                ],
              ),
            ],
            const SizedBox(height: 20),
            if (meta != null)
              _ScoreBlock(meta: meta)
            else
              Text(
                '未匹配到 Bangumi 条目，评分、吐槽和角色暂时不可用。',
                style: textTheme.bodySmall?.copyWith(fontSize: 12.5),
              ),
          ],
        );

        final chart = meta == null
            ? null
            : _RatingChart(counts: meta.ratingCounts);

        if (!wide) {
          return Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  posterBlock,
                  const SizedBox(width: 22),
                  Expanded(child: infoBlock),
                ],
              ),
              if (chart != null) ...<Widget>[
                const SizedBox(height: 26),
                ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 430),
                  child: chart,
                ),
              ],
            ],
          );
        }

        return Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            posterBlock,
            const SizedBox(width: 34),
            Expanded(child: infoBlock),
            if (chart != null) ...<Widget>[
              const SizedBox(width: 32),
              SizedBox(width: 356, child: chart),
            ],
          ],
        );
      },
    );
  }
}

/// 封面后面垫一层同图模糊色带，让首屏有颜色但不抢文字。
class _PosterWithAura extends StatelessWidget {
  const _PosterWithAura({
    required this.url,
    required this.label,
    required this.width,
    required this.height,
  });

  final String url;
  final String label;
  final double width;
  final double height;

  @override
  Widget build(BuildContext context) {
    final auraWidth = width + 28;
    final auraHeight = height + 28;

    return SizedBox(
      width: auraWidth,
      height: auraHeight,
      child: Stack(
        alignment: Alignment.center,
        children: <Widget>[
          if (url.isNotEmpty)
            Positioned.fill(
              child: ClipRRect(
                borderRadius: NexusRadii.xl,
                child: ImageFiltered(
                  imageFilter: ui.ImageFilter.blur(sigmaX: 26, sigmaY: 26),
                  child: Opacity(
                    opacity: 0.22,
                    child: NexusImage(
                      url,
                      errorWidget: const SizedBox.shrink(),
                    ),
                  ),
                ),
              ),
            ),
          _Poster(url: url, label: label, width: width, height: height),
        ],
      ),
    );
  }
}

class _Poster extends StatelessWidget {
  const _Poster({
    required this.url,
    required this.label,
    required this.width,
    required this.height,
  });

  final String url;
  final String label;
  final double width;
  final double height;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    final fallback = Container(
      color: colors.panel,
      alignment: Alignment.center,
      child: Text(label, style: textTheme.labelSmall),
    );

    return Container(
      width: width,
      height: height,
      decoration: BoxDecoration(
        borderRadius: NexusRadii.lg,
        border: Border.all(color: colors.hairline),
      ),
      clipBehavior: Clip.antiAlias,
      child: url.isEmpty
          ? fallback
          : NexusImage(url, placeholder: fallback, errorWidget: fallback),
    );
  }
}

class _ScoreBlock extends StatelessWidget {
  const _ScoreBlock({required this.meta});

  final AnimeMeta meta;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    if (meta.score <= 0) {
      return Text('Bangumi 暂无评分', style: textTheme.bodySmall);
    }

    return Row(
      crossAxisAlignment: CrossAxisAlignment.end,
      children: <Widget>[
        Text(
          meta.score.toStringAsFixed(1),
          style: textTheme.displaySmall?.copyWith(
            fontSize: 40,
            height: 1,
            color: colors.ink,
          ),
        ),
        const SizedBox(width: 12),
        Padding(
          padding: const EdgeInsets.only(bottom: 3),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text('Bangumi 评分', style: textTheme.labelSmall),
              const SizedBox(height: 3),
              Text(
                <String>[
                  if (meta.rank > 0) '排名 #${meta.rank}',
                  if (meta.votes > 0) '${_countText(meta.votes)}人评分',
                ].join(' · '),
                style: textTheme.labelMedium?.copyWith(
                  fontSize: 11,
                  color: colors.muted,
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }
}

/// 10 档评分分布。悬停或键盘聚焦某根柱子时显示人数和占比。
class _RatingChart extends StatefulWidget {
  const _RatingChart({required this.counts});

  final List<int> counts;

  @override
  State<_RatingChart> createState() => _RatingChartState();
}

class _RatingChartState extends State<_RatingChart> {
  int? _hovered;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final counts = widget.counts.length == 10
        ? widget.counts
        : const <int>[0, 0, 0, 0, 0, 0, 0, 0, 0, 0];
    final total = counts.fold<int>(0, (sum, value) => sum + value);

    if (total <= 0) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text('评分透视', style: textTheme.labelSmall),
          const SizedBox(height: 12),
          Text(
            '还没有足够的评分数据。',
            style: textTheme.bodySmall?.copyWith(
              fontSize: 12,
              color: colors.muted,
            ),
          ),
        ],
      );
    }

    final maxCount = counts.reduce(
      (left, right) => left > right ? left : right,
    );
    final active = _hovered;
    final activeCount = active == null ? 0 : counts[active];
    final activePercent = activeCount * 100 / total;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Text('评分透视', style: textTheme.labelSmall),
            const Spacer(),
            Text(
              active == null
                  ? ''
                  : '${active + 1} 分 · ${_countText(activeCount)}人 · '
                        '${activePercent.toStringAsFixed(1)}%',
              style: textTheme.bodySmall?.copyWith(
                fontSize: 11.5,
                color: active == null ? Colors.transparent : colors.ink,
              ),
            ),
          ],
        ),
        const SizedBox(height: 14),
        Row(
          crossAxisAlignment: CrossAxisAlignment.end,
          children: <Widget>[
            for (var index = 0; index < 10; index++)
              Expanded(
                child: _RatingBar(
                  key: ValueKey<String>('rating-bar-${index + 1}'),
                  score: index + 1,
                  count: counts[index],
                  height: 10 + counts[index] / maxCount * 86,
                  selected: active == index,
                  onHover: (hovered) {
                    if (hovered && _hovered != index) {
                      setState(() => _hovered = index);
                    } else if (!hovered && _hovered == index) {
                      setState(() => _hovered = null);
                    }
                  },
                ),
              ),
          ],
        ),
        const SizedBox(height: 6),
        Row(
          children: <Widget>[
            for (var index = 0; index < 10; index++)
              Expanded(
                child: Text(
                  '${index + 1}',
                  textAlign: TextAlign.center,
                  style: textTheme.labelSmall?.copyWith(
                    fontSize: 10,
                    color: active == index ? colors.ink : colors.muted,
                  ),
                ),
              ),
          ],
        ),
      ],
    );
  }
}

class _RatingBar extends StatelessWidget {
  const _RatingBar({
    super.key,
    required this.score,
    required this.count,
    required this.height,
    required this.selected,
    required this.onHover,
  });

  final int score;
  final int count;
  final double height;
  final bool selected;
  final ValueChanged<bool> onHover;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;

    return Semantics(
      label: '$score 分，$count 人评分',
      child: Focus(
        onFocusChange: onHover,
        child: MouseRegion(
          cursor: SystemMouseCursors.basic,
          onEnter: (_) => onHover(true),
          onExit: (_) => onHover(false),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 3),
            child: Align(
              alignment: Alignment.bottomCenter,
              child: AnimatedContainer(
                duration: NexusDurations.fast,
                curve: Curves.easeOut,
                height: height,
                decoration: BoxDecoration(
                  color: selected
                      ? colors.accent
                      : colors.accent.withValues(alpha: 0.42),
                  borderRadius: const BorderRadius.vertical(
                    top: Radius.circular(3),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// 页签栏：概览 / 吐槽 / 角色。
class _DetailTabBar extends StatelessWidget {
  const _DetailTabBar({
    required this.active,
    required this.colors,
    required this.onSelected,
  });

  final _DetailTab active;
  final NexusColors colors;
  final ValueChanged<_DetailTab> onSelected;

  @override
  Widget build(BuildContext context) {
    return Row(
      mainAxisAlignment: MainAxisAlignment.center,
      children: <Widget>[
        for (final tab in _DetailTab.values) ...<Widget>[
          _TabButton(
            key: ValueKey<String>('detail-tab-${tab.name}'),
            label: switch (tab) {
              _DetailTab.overview => '概览',
              _DetailTab.comments => '吐槽',
              _DetailTab.characters => '角色',
            },
            selected: tab == active,
            colors: colors,
            onTap: () => onSelected(tab),
          ),
          if (tab != _DetailTab.values.last) const SizedBox(width: 6),
        ],
      ],
    );
  }
}

class _TabButton extends StatelessWidget {
  const _TabButton({
    super.key,
    required this.label,
    required this.selected,
    required this.colors,
    required this.onTap,
  });

  final String label;
  final bool selected;
  final NexusColors colors;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final textTheme = Theme.of(context).textTheme;

    return Semantics(
      selected: selected,
      button: true,
      child: InkWell(
        onTap: onTap,
        borderRadius: NexusRadii.sm,
        child: Container(
          height: 40,
          padding: const EdgeInsets.symmetric(horizontal: 18),
          decoration: BoxDecoration(
            border: Border(
              bottom: BorderSide(
                color: selected ? colors.accent : Colors.transparent,
                width: 2,
              ),
            ),
          ),
          alignment: Alignment.center,
          child: Text(
            label,
            style: textTheme.labelMedium?.copyWith(
              fontSize: 13,
              color: selected ? colors.ink : colors.muted,
              fontWeight: selected ? FontWeight.w600 : FontWeight.w400,
            ),
          ),
        ),
      ),
    );
  }
}

class _TabBarHeaderDelegate extends SliverPersistentHeaderDelegate {
  const _TabBarHeaderDelegate({required this.colors, required this.child});

  final NexusColors colors;
  final Widget child;

  @override
  double get minExtent => 58;

  @override
  double get maxExtent => 58;

  @override
  Widget build(
    BuildContext context,
    double shrinkOffset,
    bool overlapsContent,
  ) {
    return Container(
      color: colors.ground,
      child: Column(
        children: <Widget>[
          Expanded(child: child),
          Container(height: 1, color: colors.hairline),
        ],
      ),
    );
  }

  @override
  bool shouldRebuild(covariant _TabBarHeaderDelegate oldDelegate) => true;
}

/// 概览：简介全文与 Bangumi 全部标签。
class _OverviewTab extends StatelessWidget {
  const _OverviewTab({
    required this.detail,
    required this.item,
    required this.onTagSelected,
  });

  final WorkDetail detail;
  final WorkItem item;
  final ValueChanged<String> onTagSelected;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final summary = detail.summary;
    final meta = detail.animeMeta;
    final description = meta != null && meta.summary.isNotEmpty
        ? meta.summary
        : (summary.description.isNotEmpty
              ? summary.description
              : item.description);
    final tags = meta?.tagStats ?? const <AnimeTagStat>[];

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        if (description.isNotEmpty) ...<Widget>[
          Text('简介', style: textTheme.labelSmall),
          const SizedBox(height: 12),
          _ExpandableText(
            text: description,
            style: textTheme.bodyMedium?.copyWith(fontSize: 14, height: 1.75),
            maxLines: 8,
          ),
        ] else ...<Widget>[
          Text(
            '这部作品没有提供简介。',
            style: textTheme.bodySmall?.copyWith(color: colors.muted),
          ),
        ],
        if (tags.isNotEmpty) ...<Widget>[
          const SizedBox(height: 36),
          Text('标签', style: textTheme.labelSmall),
          const SizedBox(height: 14),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: <Widget>[
              for (final tag in tags)
                _TagPill(
                  key: ValueKey<String>('detail-tag-${tag.name}'),
                  tag: tag,
                  onTap: () => onTagSelected(tag.name),
                ),
            ],
          ),
        ],
        if (meta == null) ...<Widget>[
          const SizedBox(height: 28),
          Text(
            '未匹配到 Bangumi 条目，以上信息来自数据源。',
            style: textTheme.bodySmall?.copyWith(color: colors.muted),
          ),
        ],
      ],
    );
  }
}

/// 可点击标签：点击后用标签名搜索番剧；悬停时底色、描边和文字平滑过渡。
class _TagPill extends StatefulWidget {
  const _TagPill({super.key, required this.tag, required this.onTap});

  final AnimeTagStat tag;
  final VoidCallback onTap;

  @override
  State<_TagPill> createState() => _TagPillState();
}

class _TagPillState extends State<_TagPill> {
  bool _highlighted = false;

  void _setHighlighted(bool value) {
    if (_highlighted == value) {
      return;
    }
    setState(() => _highlighted = value);
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final tag = widget.tag;
    // 系统开启“减少动效”时直接切换颜色，不做过渡。
    final duration = MediaQuery.disableAnimationsOf(context)
        ? Duration.zero
        : const Duration(milliseconds: 140);

    return Semantics(
      button: true,
      label: tag.count > 0 ? '${tag.name}，${_countText(tag.count)}人' : tag.name,
      child: InkWell(
        onTap: widget.onTap,
        onHover: _setHighlighted,
        onFocusChange: _setHighlighted,
        borderRadius: NexusRadii.sm,
        child: AnimatedContainer(
          duration: duration,
          curve: Curves.easeOut,
          padding: const EdgeInsets.symmetric(horizontal: 11, vertical: 6),
          decoration: BoxDecoration(
            color: _highlighted
                ? colors.accent.withValues(alpha: 0.08)
                : Colors.transparent,
            borderRadius: NexusRadii.sm,
            border: Border.all(
              color: _highlighted
                  ? colors.accent.withValues(alpha: 0.55)
                  : colors.hairline,
            ),
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              AnimatedDefaultTextStyle(
                duration: duration,
                curve: Curves.easeOut,
                style:
                    textTheme.bodySmall?.copyWith(
                      fontSize: 12.5,
                      color: _highlighted ? colors.accent : colors.ink,
                    ) ??
                    const TextStyle(fontSize: 12.5),
                child: Text(tag.name),
              ),
              if (tag.count > 0) ...<Widget>[
                const SizedBox(width: 7),
                AnimatedDefaultTextStyle(
                  duration: duration,
                  curve: Curves.easeOut,
                  style:
                      textTheme.labelSmall?.copyWith(
                        fontSize: 10,
                        color: _highlighted
                            ? colors.accent.withValues(alpha: 0.8)
                            : colors.muted,
                      ) ??
                      const TextStyle(fontSize: 10),
                  child: Text(_countText(tag.count)),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}

class _CommentRow extends StatelessWidget {
  const _CommentRow({required this.comment, required this.imageProxyUrl});

  final AnimeComment comment;
  final String Function(String) imageProxyUrl;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final name = comment.userName.isEmpty ? '匿名用户' : comment.userName;
    final date = _formatCommentDate(comment.updatedAt);

    return Container(
      padding: const EdgeInsets.symmetric(vertical: 18),
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: colors.hairline)),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          _CommentAvatar(url: imageProxyUrl(comment.avatarUrl), name: name),
          const SizedBox(width: 14),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  name,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.labelMedium?.copyWith(
                    fontSize: 12.5,
                    color: colors.ink,
                  ),
                ),
                if (date.isNotEmpty) ...<Widget>[
                  const SizedBox(height: 4),
                  Text(
                    date,
                    style: textTheme.labelSmall?.copyWith(
                      fontSize: 10.5,
                      color: colors.muted,
                    ),
                  ),
                ],
                const SizedBox(height: 8),
                _ExpandableText(
                  text: comment.content,
                  style: textTheme.bodySmall?.copyWith(
                    fontSize: 13,
                    height: 1.65,
                    color: colors.ink,
                  ),
                  maxLines: 6,
                ),
              ],
            ),
          ),
          // 评分固定靠右，和日期不在同一行，长昵称或没有日期都不会把日期挤歪。
          if (comment.rate > 0) ...<Widget>[
            const SizedBox(width: 16),
            _CommentScore(rate: comment.rate),
          ],
        ],
      ),
    );
  }
}

/// 吐槽右侧的大号评分。
class _CommentScore extends StatelessWidget {
  const _CommentScore({required this.rate});

  final int rate;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;

    return Semantics(
      label: '评分 $rate 分',
      child: ExcludeSemantics(
        child: Text.rich(
          TextSpan(
            children: <InlineSpan>[
              TextSpan(
                text: '$rate',
                style: TextStyle(
                  fontSize: 24,
                  height: 1,
                  fontWeight: FontWeight.w600,
                  color: colors.accent,
                  fontFeatures: const <ui.FontFeature>[
                    ui.FontFeature.tabularFigures(),
                  ],
                ),
              ),
              TextSpan(
                text: ' 分',
                style: TextStyle(fontSize: 11, color: colors.muted),
              ),
            ],
          ),
          textAlign: TextAlign.right,
        ),
      ),
    );
  }
}

class _CommentAvatar extends StatelessWidget {
  const _CommentAvatar({required this.url, required this.name});

  final String url;
  final String name;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final fallback = Container(
      color: colors.panel,
      alignment: Alignment.center,
      child: Text(
        name.characters.isEmpty ? '?' : name.characters.first,
        style: textTheme.labelSmall,
      ),
    );

    return ClipOval(
      child: SizedBox(
        width: 38,
        height: 38,
        child: url.isEmpty
            ? fallback
            : NexusImage(url, placeholder: fallback, errorWidget: fallback),
      ),
    );
  }
}

class _CommentFooter extends StatelessWidget {
  const _CommentFooter({
    required this.loading,
    required this.error,
    required this.hasMore,
    required this.onRetry,
  });

  final bool loading;
  final String? error;
  final bool hasMore;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    if (loading) {
      return Padding(
        padding: const EdgeInsets.symmetric(vertical: 18),
        child: Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: <Widget>[
            const SizedBox(
              width: 14,
              height: 14,
              child: CircularProgressIndicator(strokeWidth: 1.8),
            ),
            const SizedBox(width: 10),
            Text(
              '正在加载更多吐槽…',
              style: textTheme.bodySmall?.copyWith(
                fontSize: 12,
                color: colors.muted,
              ),
            ),
          ],
        ),
      );
    }
    if (error != null) {
      return Padding(
        padding: const EdgeInsets.symmetric(vertical: 12),
        child: Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: <Widget>[
            Flexible(
              child: Text(
                error!,
                style: textTheme.bodySmall?.copyWith(
                  fontSize: 12,
                  color: colors.danger,
                ),
              ),
            ),
            const SizedBox(width: 8),
            TextButton(onPressed: onRetry, child: const Text('重试')),
          ],
        ),
      );
    }
    if (!hasMore) {
      return Padding(
        padding: const EdgeInsets.symmetric(vertical: 20),
        child: Text(
          '已经看到全部吐槽了',
          textAlign: TextAlign.center,
          style: textTheme.bodySmall?.copyWith(
            fontSize: 12,
            color: colors.muted,
          ),
        ),
      );
    }
    return const SizedBox(height: 12);
  }
}

class _CharacterCard extends StatefulWidget {
  const _CharacterCard({required this.character, required this.imageProxyUrl});

  final AnimeCharacter character;
  final String Function(String) imageProxyUrl;

  @override
  State<_CharacterCard> createState() => _CharacterCardState();
}

class _CharacterCardState extends State<_CharacterCard> {
  bool _hovered = false;

  Future<void> _open() async {
    final opened = await openExternalUrl(
      'https://bgm.tv/character/${widget.character.id}',
    );
    if (!mounted || opened) {
      return;
    }
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(content: Text('无法打开链接，请检查网络或稍后重试。'), width: 360),
    );
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final character = widget.character;
    final avatarUrl = widget.imageProxyUrl(character.avatarUrl);
    final fallback = Container(
      color: colors.panel,
      alignment: Alignment.center,
      child: Text(
        character.name.characters.isEmpty
            ? '?'
            : character.name.characters.first,
        style: textTheme.displaySmall?.copyWith(fontSize: 24),
      ),
    );

    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => setState(() => _hovered = true),
      onExit: (_) => setState(() => _hovered = false),
      child: Semantics(
        button: true,
        label: '打开 ${character.name} 的 Bangumi 角色页',
        child: InkWell(
          onTap: () => unawaited(_open()),
          borderRadius: NexusRadii.md,
          child: AnimatedContainer(
            duration: NexusDurations.fast,
            width: 158,
            padding: const EdgeInsets.fromLTRB(12, 14, 12, 12),
            decoration: BoxDecoration(
              color: _hovered ? colors.panel : Colors.transparent,
              borderRadius: NexusRadii.md,
              border: Border.all(
                color: _hovered ? colors.strong : Colors.transparent,
              ),
            ),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                ClipRRect(
                  borderRadius: BorderRadius.circular(12),
                  child: SizedBox(
                    width: 92,
                    height: 92,
                    child: avatarUrl.isEmpty
                        ? fallback
                        : NexusImage(
                            avatarUrl,
                            placeholder: fallback,
                            errorWidget: fallback,
                          ),
                  ),
                ),
                const SizedBox(height: 10),
                Text(
                  character.name,
                  maxLines: 2,
                  textAlign: TextAlign.center,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.labelMedium?.copyWith(
                    fontSize: 12,
                    color: colors.ink,
                  ),
                ),
                if (character.relation.isNotEmpty) ...<Widget>[
                  const SizedBox(height: 3),
                  Text(
                    character.relation,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: textTheme.labelSmall?.copyWith(
                      fontSize: 10,
                      color: colors.muted,
                    ),
                  ),
                ],
                if (character.actorName.isNotEmpty) ...<Widget>[
                  const SizedBox(height: 5),
                  Text(
                    'CV ${character.actorName}',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    textAlign: TextAlign.center,
                    style: textTheme.labelSmall?.copyWith(
                      fontSize: 10,
                      color: colors.muted,
                    ),
                  ),
                ],
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _InlineState extends StatelessWidget {
  const _InlineState({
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
      padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 30),
      decoration: BoxDecoration(
        color: colors.panel,
        borderRadius: NexusRadii.lg,
        border: Border.all(color: colors.hairline),
      ),
      child: Column(
        children: <Widget>[
          Text(title, style: textTheme.titleMedium),
          const SizedBox(height: 8),
          Text(
            message,
            textAlign: TextAlign.center,
            style: textTheme.bodySmall?.copyWith(color: colors.muted),
          ),
          const SizedBox(height: 16),
          OutlinedButton(onPressed: onAction, child: Text(actionLabel)),
        ],
      ),
    );
  }
}

/// 超过行数时折叠，避免一篇长评占满整屏；展开后仍优先保证可读性。
class _ExpandableText extends StatefulWidget {
  const _ExpandableText({
    required this.text,
    required this.style,
    required this.maxLines,
  });

  final String text;
  final TextStyle? style;
  final int maxLines;

  @override
  State<_ExpandableText> createState() => _ExpandableTextState();
}

class _ExpandableTextState extends State<_ExpandableText> {
  bool _expanded = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final style = widget.style ?? DefaultTextStyle.of(context).style;

    return LayoutBuilder(
      builder: (context, constraints) {
        final painter = TextPainter(
          text: TextSpan(text: widget.text, style: style),
          maxLines: widget.maxLines,
          textDirection: Directionality.of(context),
          textScaler: MediaQuery.textScalerOf(context),
        )..layout(maxWidth: constraints.maxWidth);
        final exceeds = painter.didExceedMaxLines;

        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Text(
              widget.text,
              style: style,
              maxLines: _expanded ? null : widget.maxLines,
              overflow: _expanded
                  ? TextOverflow.visible
                  : TextOverflow.ellipsis,
            ),
            if (exceeds || _expanded) ...<Widget>[
              const SizedBox(height: 6),
              InkWell(
                onTap: () => setState(() => _expanded = !_expanded),
                borderRadius: NexusRadii.xs,
                child: Padding(
                  padding: const EdgeInsets.symmetric(vertical: 3),
                  child: Text(
                    _expanded ? '收起' : '展开全部',
                    style: textTheme.labelMedium?.copyWith(
                      fontSize: 11.5,
                      color: colors.accent,
                    ),
                  ),
                ),
              ),
            ],
          ],
        );
      },
    );
  }
}

String _formatCommentDate(int epochSeconds) {
  if (epochSeconds <= 0) {
    return '';
  }
  final date = DateTime.fromMillisecondsSinceEpoch(epochSeconds * 1000);
  String two(int value) => value.toString().padLeft(2, '0');
  return '${date.year}-${two(date.month)}-${two(date.day)}';
}

String _countText(int value) {
  if (value >= 10000) {
    return '${(value / 10000).toStringAsFixed(1)} 万';
  }
  return '$value';
}

/// 小说 / 漫画目录。
///
/// 当前版本不做站内阅读器，章节点击后交给系统浏览器；
/// 这样既能看到来源站的真实内容，也不会把章节页塞进播放器。
class _ChapterDialog extends StatelessWidget {
  const _ChapterDialog({required this.detail});

  final WorkDetail detail;

  Future<void> _openUrl(BuildContext context, String url) async {
    final opened = await openExternalUrl(url);
    if (!context.mounted || opened) {
      return;
    }
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(content: Text('无法打开链接，请检查网络或稍后重试。'), width: 360),
    );
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final units = detail.units;
    final isComic = detail.summary.type == WorkType.comic;
    final unitName = isComic ? '话' : '章';
    final sourcePage = detail.summary.detailUrl;
    final height = (MediaQuery.sizeOf(context).height * 0.72).clamp(
      360.0,
      640.0,
    );

    return Dialog(
      backgroundColor: colors.panel,
      insetPadding: const EdgeInsets.all(24),
      shape: const RoundedRectangleBorder(borderRadius: NexusRadii.lg),
      child: SizedBox(
        width: 620,
        height: height,
        child: Column(
          children: <Widget>[
            Padding(
              padding: const EdgeInsets.fromLTRB(24, 20, 14, 14),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        Text('目录', style: textTheme.titleMedium),
                        const SizedBox(height: 4),
                        Text(
                          '共 ${units.length} $unitName · 章节在系统浏览器打开',
                          style: textTheme.bodySmall?.copyWith(
                            color: colors.muted,
                          ),
                        ),
                      ],
                    ),
                  ),
                  IconButton(
                    tooltip: '关闭目录',
                    onPressed: () => Navigator.of(context).pop(),
                    icon: Icon(Icons.close, size: 18, color: colors.muted),
                    style: IconButton.styleFrom(
                      shape: const RoundedRectangleBorder(
                        borderRadius: NexusRadii.sm,
                      ),
                    ),
                  ),
                ],
              ),
            ),
            Divider(color: colors.hairline, height: 1),
            Expanded(
              child: units.isEmpty
                  ? Center(
                      child: Padding(
                        padding: const EdgeInsets.all(24),
                        child: Column(
                          mainAxisSize: MainAxisSize.min,
                          children: <Widget>[
                            Text('来源没有返回章节列表。', style: textTheme.bodyMedium),
                            const SizedBox(height: 12),
                            OutlinedButton(
                              onPressed: sourcePage.isEmpty
                                  ? null
                                  : () => _openUrl(context, sourcePage),
                              child: const Text('打开来源页'),
                            ),
                          ],
                        ),
                      ),
                    )
                  : ListView.separated(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 8,
                        vertical: 6,
                      ),
                      itemCount: units.length,
                      separatorBuilder: (context, index) => Divider(
                        color: colors.hairline,
                        height: 1,
                        indent: 52,
                      ),
                      itemBuilder: (context, index) {
                        final unit = units[index];
                        return InkWell(
                          onTap: unit.url.isEmpty
                              ? null
                              : () => _openUrl(context, unit.url),
                          hoverColor: colors.accent.withValues(alpha: 0.04),
                          borderRadius: NexusRadii.sm,
                          child: Padding(
                            padding: const EdgeInsets.symmetric(
                              horizontal: 8,
                              vertical: 10,
                            ),
                            child: Row(
                              children: <Widget>[
                                SizedBox(
                                  width: 44,
                                  child: Text(
                                    '${index + 1}',
                                    style: textTheme.labelMedium?.copyWith(
                                      fontSize: 10.5,
                                      color: colors.muted,
                                    ),
                                  ),
                                ),
                                Expanded(
                                  child: Text(
                                    unit.label,
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: textTheme.bodyMedium?.copyWith(
                                      fontSize: 13.5,
                                    ),
                                  ),
                                ),
                                const SizedBox(width: 12),
                                Icon(
                                  Icons.open_in_new,
                                  size: 14,
                                  color: colors.muted,
                                ),
                              ],
                            ),
                          ),
                        );
                      },
                    ),
            ),
            Divider(color: colors.hairline, height: 1),
            Padding(
              padding: const EdgeInsets.fromLTRB(24, 10, 16, 10),
              child: Row(
                children: <Widget>[
                  Expanded(
                    child: Text(
                      '内容来自 ${detail.summary.sourceName}',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.bodySmall?.copyWith(color: colors.muted),
                    ),
                  ),
                  TextButton(
                    onPressed: sourcePage.isEmpty
                        ? null
                        : () => _openUrl(context, sourcePage),
                    child: const Text('打开来源页'),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
