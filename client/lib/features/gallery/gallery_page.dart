import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../design/tokens.dart';
import '../catalog/widgets/catalog_states.dart';
import '../shared/site_top_bar.dart';
import 'controller/gallery_search_controller.dart';
import 'data/gallery_repository.dart';
import 'gallery_detail_page.dart';
import 'model/gallery_models.dart';
import 'widgets/gallery_filter_rail.dart';
import 'widgets/gallery_skeleton.dart';
import 'widgets/gallery_tile.dart';
import 'widgets/gallery_viewer.dart';

/// 图库页：检索图集与插画，点图集进入逐张浏览。
class GalleryPage extends ConsumerStatefulWidget {
  const GalleryPage({super.key, this.onNavigate});

  final ValueChanged<SiteSection>? onNavigate;

  @override
  ConsumerState<GalleryPage> createState() => _GalleryPageState();
}

class _GalleryPageState extends ConsumerState<GalleryPage> {
  late final GallerySearchController _controller;
  final TextEditingController _searchController = TextEditingController();
  final FocusNode _searchFocus = FocusNode();

  @override
  void initState() {
    super.initState();
    _controller = GallerySearchController(
      repository: ref.read(galleryRepositoryProvider),
    );
    unawaited(_controller.initialize());
  }

  @override
  void dispose() {
    _controller.dispose();
    _searchController.dispose();
    _searchFocus.dispose();
    super.dispose();
  }

  void _submit(String value) {
    unawaited(_controller.search(value));
  }

  void _searchKeyword(String keyword) {
    _searchController.text = keyword;
    _searchController.selection = TextSelection.collapsed(
      offset: keyword.length,
    );
    unawaited(_controller.search(keyword));
  }

  Future<void> _openEntry(GalleryEntry entry) async {
    if (entry.isGallery) {
      final favorited = await Navigator.of(context).push<bool>(
        MaterialPageRoute<bool>(
          builder: (context) => GalleryDetailPage(entry: entry),
        ),
      );
      // 详情页改了收藏状态时，回到网格要立即同步，避免心形还是旧的。
      if (favorited != null && mounted) {
        _controller.markFavorited(entry, favorited);
      }
      return;
    }
    final url = entry.url.isNotEmpty ? entry.url : entry.galleryUrl;
    if (url.isEmpty) {
      if (!mounted) {
        return;
      }
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('这条内容没有可用地址，可能只有缩略图。'),
          behavior: SnackBarBehavior.floating,
          width: 320,
        ),
      );
      return;
    }
    await showGalleryViewer(
      context,
      images: <GalleryMedia>[
        GalleryMedia(type: 'image', url: url, displayUrl: entry.displayUrl),
      ],
      title: entry.title,
    );
  }

  /// 收藏菜单已经把状态写进后端，这里只同步网格上的收藏标记。
  void _syncFavorite(GalleryEntry entry, bool favorited) {
    _controller.markFavorited(entry, favorited);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: Focus(
        autofocus: true,
        child: Column(
          children: <Widget>[
            SiteTopBar(
              active: SiteSection.gallery,
              onNavigate: widget.onNavigate,
              searchController: _searchController,
              searchFocusNode: _searchFocus,
              onSearch: _submit,
              searchHint: '搜索图集、插画、角色或画师',
            ),
            Expanded(
              child: CallbackShortcuts(
                bindings: <ShortcutActivator, VoidCallback>{
                  const SingleActivator(
                    LogicalKeyboardKey.keyF,
                    control: true,
                  ): () {
                    _searchFocus.requestFocus();
                    _searchController.selection = TextSelection(
                      baseOffset: 0,
                      extentOffset: _searchController.text.length,
                    );
                  },
                },
                child: ListenableBuilder(
                  listenable: _controller,
                  builder: (context, _) => _buildBody(context),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildBody(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return SingleChildScrollView(
      padding: const EdgeInsets.fromLTRB(40, 34, 40, 60),
      child: Align(
        alignment: Alignment.topCenter,
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 1400),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              GalleryFilterRail(
                type: _controller.type,
                sources: _controller.sources,
                selectedSource: _controller.selectedSource,
                sourcesLoading: _controller.sourcesLoading,
                sourcesError: _controller.sourcesError,
                onRetrySources: () => unawaited(_controller.loadSources()),
                onTypeChanged: (type) =>
                    unawaited(_controller.changeType(type)),
                onSourceChanged: (source) =>
                    unawaited(_controller.selectSource(source)),
              ),
              const SizedBox(width: 40),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Container(
                      padding: const EdgeInsets.only(bottom: 8),
                      decoration: BoxDecoration(
                        border: Border(bottom: BorderSide(color: colors.ink)),
                      ),
                      child: Row(
                        crossAxisAlignment: CrossAxisAlignment.end,
                        children: <Widget>[
                          Expanded(
                            child: Text(
                              _controller.hasSearched
                                  ? '“${_controller.keyword}”的${_controller.type.label}'
                                  : '图库',
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: textTheme.displaySmall?.copyWith(
                                fontSize: 20,
                                height: 1.3,
                              ),
                            ),
                          ),
                          const SizedBox(width: 16),
                          Text(_countLabel(), style: textTheme.labelSmall),
                        ],
                      ),
                    ),
                    const SizedBox(height: 8),
                    Text(
                      _controller.type == GalleryType.album
                          ? '整组图集按来源合并展示，点开后可逐张浏览。'
                          : '单张插画按来源合并展示，点开直接看大图。',
                      style: textTheme.bodySmall?.copyWith(color: colors.muted),
                    ),
                    const SizedBox(height: 22),
                    _buildState(context),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  String _countLabel() {
    if (_controller.phase == GalleryPhase.loading) {
      return '检索中…';
    }
    if (_controller.phase == GalleryPhase.ready) {
      final total = _controller.total;
      if (total > 0) {
        return '第 ${_controller.current} 页 · ${_controller.items.length} / $total 条';
      }
      return '第 ${_controller.current} 页 · ${_controller.items.length} 条';
    }
    return '';
  }

  Widget _buildState(BuildContext context) {
    if (_controller.phase == GalleryPhase.loading) {
      return const GallerySkeleton();
    }
    if (_controller.phase == GalleryPhase.failed) {
      return CatalogMessageState(
        title: _controller.error ?? '图库检索失败',
        message: _controller.errorDetail ?? '本地服务没有返回结果。可以重试，或换个关键词。',
        actions: <Widget>[
          CatalogAction(
            label: '重试',
            primary: true,
            onPressed: () => unawaited(_controller.retry()),
          ),
        ],
      );
    }
    if (!_controller.hasSearched &&
        !_controller.sourcesLoading &&
        _controller.sources.isEmpty) {
      if (_controller.sourcesError != null) {
        return CatalogMessageState(
          title: _controller.sourcesError!,
          message: '图库来源没有读取成功，筛选暂时不可用。可以重试，或先切到其他类型。',
          actions: <Widget>[
            CatalogAction(
              label: '重试读取来源',
              primary: true,
              onPressed: () => unawaited(_controller.loadSources()),
            ),
          ],
        );
      }
      return CatalogMessageState(
        title: '${_controller.type.label}还没有配置图库来源',
        message: '可以在脚本工坊新增图库脚本，或切到已有来源的类型。',
        actions: <Widget>[
          if (_controller.type != GalleryType.album)
            CatalogAction(
              label: '去看图集',
              primary: true,
              onPressed: () =>
                  unawaited(_controller.changeType(GalleryType.album)),
            ),
        ],
      );
    }
    if (!_controller.hasSearched) {
      return _GalleryIdleState(
        hotKeywords: _controller.hotKeywords,
        onSearch: _searchKeyword,
      );
    }
    if (_controller.phase == GalleryPhase.empty) {
      return CatalogMessageState(
        title: '没有找到“${_controller.keyword}”相关的${_controller.type.label}',
        message: _controller.selectedSource == null
            ? '图库来源对关键词比较敏感，可以换角色名、作品名或英文标签再试。'
            : '当前只在这个来源里搜索。可以切回全部来源，或换个关键词。',
        actions: <Widget>[
          if (_controller.selectedSource != null)
            CatalogAction(
              label: '搜全部来源',
              onPressed: () => unawaited(_controller.selectSource(null)),
            ),
          CatalogAction(
            label: '换关键词',
            primary: true,
            onPressed: () {
              _searchFocus.requestFocus();
              _searchController.selection = TextSelection(
                baseOffset: 0,
                extentOffset: _searchController.text.length,
              );
            },
          ),
        ],
      );
    }
    if (_controller.phase == GalleryPhase.ready) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          LayoutBuilder(
            builder: (context, constraints) {
              final columns = (constraints.maxWidth / 200).floor().clamp(2, 6);
              const spacing = 24.0;
              final itemWidth =
                  (constraints.maxWidth - (columns - 1) * spacing) / columns;
              final itemHeight = itemWidth * 4 / 3 + 82;
              return GridView.builder(
                shrinkWrap: true,
                physics: const NeverScrollableScrollPhysics(),
                itemCount: _controller.items.length,
                gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                  crossAxisCount: columns,
                  crossAxisSpacing: spacing,
                  mainAxisSpacing: 30,
                  mainAxisExtent: itemHeight,
                ),
                itemBuilder: (context, index) {
                  final entry = _controller.items[index];
                  return GalleryTile(
                    key: ValueKey<String>(entry.targetUrl),
                    number:
                        (_controller.current - 1) *
                            GallerySearchController.pageSize +
                        index +
                        1,
                    entry: entry,
                    favorited: _controller.isFavorited(entry),
                    onFavoriteChanged: (favorited) =>
                        _syncFavorite(entry, favorited),
                    onTap: () => unawaited(_openEntry(entry)),
                  );
                },
              );
            },
          ),
          const SizedBox(height: 18),
          _Pager(
            current: _controller.current,
            hasPrevious: _controller.hasPrevious,
            hasNext: _controller.hasNext,
            onPrevious: () => unawaited(_controller.previousPage()),
            onNext: () => unawaited(_controller.nextPage()),
          ),
          const SizedBox(height: 22),
          Text(
            '图片来自本地已启用的图库来源；封面加载失败时会显示来源占位，不影响打开图集。',
            style: Theme.of(context).textTheme.labelSmall,
          ),
        ],
      );
    }
    return const SizedBox.shrink();
  }
}

class _GalleryIdleState extends StatelessWidget {
  const _GalleryIdleState({required this.hotKeywords, required this.onSearch});

  final List<String> hotKeywords;
  final ValueChanged<String> onSearch;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Padding(
      padding: const EdgeInsets.only(top: 24),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text('输入关键词开始浏览', style: textTheme.headlineSmall),
          const SizedBox(height: 8),
          Text(
            '搜索会在已启用的图库来源里查找。图集进入详情逐张看，单图直接打开大图。',
            style: textTheme.bodySmall,
          ),
          if (hotKeywords.isNotEmpty) ...<Widget>[
            const SizedBox(height: 34),
            Text('热门', style: textTheme.labelSmall),
            const SizedBox(height: 12),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: <Widget>[
                for (final keyword in hotKeywords)
                  InkWell(
                    onTap: () => onSearch(keyword),
                    child: Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 14,
                        vertical: 8,
                      ),
                      decoration: BoxDecoration(
                        border: Border.all(color: colors.hairline),
                        borderRadius: NexusRadii.md,
                      ),
                      child: Text(keyword, style: textTheme.bodyMedium),
                    ),
                  ),
              ],
            ),
          ],
        ],
      ),
    );
  }
}

class _Pager extends StatelessWidget {
  const _Pager({
    required this.current,
    required this.hasPrevious,
    required this.hasNext,
    required this.onPrevious,
    required this.onNext,
  });

  final int current;
  final bool hasPrevious;
  final bool hasNext;
  final VoidCallback onPrevious;
  final VoidCallback onNext;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    Widget action(String label, bool enabled, VoidCallback onTap) {
      return TextButton(
        onPressed: enabled ? onTap : null,
        style: TextButton.styleFrom(
          foregroundColor: colors.ink,
          disabledForegroundColor: colors.muted.withValues(alpha: 0.4),
          padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
          minimumSize: Size.zero,
          tapTargetSize: MaterialTapTargetSize.shrinkWrap,
          textStyle: textTheme.bodySmall,
        ),
        child: Text(label),
      );
    }

    return Row(
      children: <Widget>[
        action('← 上一页', hasPrevious, onPrevious),
        const SizedBox(width: 6),
        Text('第 $current 页', style: textTheme.labelSmall),
        const SizedBox(width: 6),
        action('下一页 →', hasNext, onNext),
      ],
    );
  }
}
