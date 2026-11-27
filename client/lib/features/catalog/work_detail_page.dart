import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../design/tokens.dart';
import '../player/theater_page.dart';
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
import 'widgets/work_detail/work_detail_chapter_dialog.dart';
import 'widgets/work_detail/work_detail_characters.dart';
import 'widgets/work_detail/work_detail_comments.dart';
import 'widgets/work_detail/work_detail_header.dart';
import 'widgets/work_detail/work_detail_hero.dart';
import 'widgets/work_detail/work_detail_overview.dart';
import 'widgets/work_detail/work_detail_tabs.dart';
import 'widgets/work_detail/work_detail_text.dart';
import 'widgets/work_detail/work_detail_top_bar.dart';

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

class _WorkDetailPageState extends ConsumerState<WorkDetailPage> {
  late final CatalogRepository _repository;
  late final WorkDetailController _controller;
  final ScrollController _scrollController = ScrollController();
  WorkDetailTab _tab = WorkDetailTab.overview;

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
    if (_tab != WorkDetailTab.comments ||
        !_scrollController.hasClients ||
        _controller.commentsLoading ||
        !_controller.commentsHasMore) {
      return;
    }
    if (_scrollController.position.extentAfter < 420) {
      unawaited(_controller.loadComments());
    }
  }

  void _switchTab(WorkDetailTab tab) {
    if (_tab == tab) {
      return;
    }
    setState(() => _tab = tab);
    if (tab == WorkDetailTab.comments &&
        !_controller.commentsLoaded &&
        !_controller.commentsLoading) {
      unawaited(_controller.loadComments(reset: true));
    }
    if (tab == WorkDetailTab.characters &&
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
      builder: (context) => WorkDetailChapterDialog(detail: detail),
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
        backgroundColor: Theme.of(context).extension<AtsumeColors>()!.panel,
        shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.lg),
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
    final colors = Theme.of(context).extension<AtsumeColors>()!;

    return Scaffold(
      backgroundColor: colors.ground,
      body: Column(
        children: <Widget>[
          WorkDetailTopBar(onBack: () => Navigator.of(context).pop()),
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
                final currentTab = hasBangumi ? _tab : WorkDetailTab.overview;
                return Stack(
                  children: <Widget>[
                    CustomScrollView(
                      controller: _scrollController,
                      slivers: <Widget>[
                        SliverToBoxAdapter(
                          child: _centered(
                            WorkDetailHero(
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
                              WorkDetailCacheNotice(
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
                            delegate: WorkDetailTabBarHeaderDelegate(
                              colors: colors,
                              child: WorkDetailTabBar(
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
                      child: WorkDetailStartPlayButton(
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
    WorkDetailTab tab,
  ) {
    return switch (tab) {
      WorkDetailTab.overview => <Widget>[
        SliverToBoxAdapter(
          child: _centered(
            WorkDetailOverviewTab(
              detail: detail,
              item: widget.item,
              onTagSelected: _searchTag,
            ),
            padding: const EdgeInsets.fromLTRB(40, 28, 40, 24),
            maxWidth: 920,
          ),
        ),
      ],
      WorkDetailTab.comments => _commentSlivers(context),
      WorkDetailTab.characters => _characterSlivers(context),
    };
  }

  List<Widget> _commentSlivers(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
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
              WorkDetailInlineState(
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
            WorkDetailInlineState(
              title: '还没有人写吐槽',
              message: '这部作品暂时没有公开短评，可以先看简介或角色。',
              actionLabel: '看简介',
              onAction: () => _switchTab(WorkDetailTab.overview),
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
          WorkDetailCommentRow(
            comment: comments[index],
            imageProxyUrl: _repository.imageProxyUrl,
          ),
          padding: const EdgeInsets.symmetric(horizontal: 40),
          maxWidth: 920,
        ),
      ),
      SliverToBoxAdapter(
        child: _centered(
          WorkDetailCommentFooter(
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
    final colors = Theme.of(context).extension<AtsumeColors>()!;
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
              WorkDetailInlineState(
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
            WorkDetailInlineState(
              title: '没有角色资料',
              message: '这部作品在 Bangumi 还没有角色表，可以先看简介。',
              actionLabel: '看简介',
              onAction: () => _switchTab(WorkDetailTab.overview),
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
                    WorkDetailCharacterCard(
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
