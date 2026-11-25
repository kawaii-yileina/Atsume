import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../design/tokens.dart';
import '../shared/site_top_bar.dart';
import 'controller/catalog_search_controller.dart';
import 'data/catalog_repository.dart';
import 'model/work_models.dart';
import 'widgets/catalog_filter_rail.dart';
import 'widgets/catalog_result_row.dart';
import 'widgets/catalog_states.dart';
import 'work_detail_page.dart';

/// 跨页搜索指令：发现页顶栏提交关键字，详情页标签提交标签，
/// 工作区切到索引页后由索引页执行同一套搜索流程。
class CatalogSearchCommand {
  const CatalogSearchCommand.keyword(this.keyword) : tag = null;

  const CatalogSearchCommand.tag(this.tag) : keyword = null;

  /// 关键字搜索内容；标签搜索时为空。
  final String? keyword;

  /// 标签搜索的标签；关键字搜索时为空。
  final String? tag;

  /// 写回搜索框的文本，标签模式保持 `tag:` 前缀，用户一眼能看出是标签搜索。
  String get inputText => tag != null ? 'tag:$tag' : (keyword ?? '');
}

class CatalogSearchRequest extends Notifier<CatalogSearchCommand?> {
  @override
  CatalogSearchCommand? build() => null;

  void request(CatalogSearchCommand command) {
    state = command;
  }

  void consume() {
    state = null;
  }
}

final NotifierProvider<CatalogSearchRequest, CatalogSearchCommand?>
catalogSearchRequestProvider =
    NotifierProvider<CatalogSearchRequest, CatalogSearchCommand?>(
      CatalogSearchRequest.new,
    );

/// 索引页：搜索作品，点整行进详情。
///
/// 页面只负责布局与输入，搜索状态在 [CatalogSearchController] 里。
class CatalogSearchPage extends ConsumerStatefulWidget {
  const CatalogSearchPage({super.key, this.onNavigate});

  /// 顶栏导航回调；由工作区提供，独立打开页面时可以为空。
  final ValueChanged<SiteSection>? onNavigate;

  @override
  ConsumerState<CatalogSearchPage> createState() => _CatalogSearchPageState();
}

class _CatalogSearchPageState extends ConsumerState<CatalogSearchPage> {
  late final CatalogSearchController _controller;
  final TextEditingController _searchController = TextEditingController();
  final FocusNode _searchFocus = FocusNode();

  @override
  void initState() {
    super.initState();
    _controller = CatalogSearchController(
      repository: ref.read(catalogRepositoryProvider),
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

  /// 标签搜索：搜索框显示 `tag:标签名`，结果来自 Bangumi 的标签筛选。
  void _searchTag(String tag) {
    final input = 'tag:$tag';
    _searchController.text = input;
    _searchController.selection = TextSelection.collapsed(offset: input.length);
    unawaited(_controller.searchByTag(tag));
  }

  /// 清掉标签筛选，回到未搜索状态；搜索框也一起清空，避免残留 `tag:` 前缀。
  void _clearTag() {
    _searchController.clear();
    _controller.clear();
  }

  void _openDetail(WorkItem item) {
    Navigator.of(context).push<void>(
      MaterialPageRoute<void>(
        builder: (context) =>
            WorkDetailPage(item: item, onNavigate: widget.onNavigate),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    // 发现页顶栏或详情页标签提交的指令在这里落地：先回填输入框，再走同一套搜索流程。
    ref.listen<CatalogSearchCommand?>(catalogSearchRequestProvider, (
      previous,
      next,
    ) {
      if (next == null) {
        return;
      }
      final tag = next.tag;
      final keyword = next.keyword;
      if (tag != null && tag.isNotEmpty) {
        _searchTag(tag);
      } else if (keyword != null && keyword.isNotEmpty) {
        _searchKeyword(keyword);
      }
      ref.read(catalogSearchRequestProvider.notifier).consume();
    });
    return Scaffold(
      body: Focus(
        autofocus: true,
        child: Column(
          children: <Widget>[
            SiteTopBar(
              active: SiteSection.catalog,
              onNavigate: widget.onNavigate,
              searchController: _searchController,
              searchFocusNode: _searchFocus,
              onSearch: _submit,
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
              CatalogFilterRail(
                type: _controller.type,
                sources: _controller.sources,
                selectedSource: _controller.selectedSource,
                sourcesLoading: _controller.sourcesLoading,
                onTypeChanged: (type) =>
                    unawaited(_controller.changeType(type)),
                onSourceChanged: (source) =>
                    unawaited(_controller.selectSource(source)),
              ),
              const SizedBox(width: 44),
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
                              _titleLabel(),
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
                    if (_controller.tag != null) ...<Widget>[
                      const SizedBox(height: 12),
                      _ActiveTagChip(tag: _controller.tag!, onClear: _clearTag),
                    ],
                    const SizedBox(height: 14),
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

  /// 标题按当前搜索方式区分关键字和标签，避免用户以为标签被当成了关键字。
  String _titleLabel() {
    final tag = _controller.tag;
    if (tag != null) {
      return '标签「$tag」的${_controller.type.label}';
    }
    if (_controller.hasSearched) {
      return '“${_controller.keyword}”的${_controller.type.label}';
    }
    return '搜索';
  }

  String _countLabel() {
    if (_controller.phase == SearchPhase.loading) {
      return '搜索中…';
    }
    if (_controller.phase == SearchPhase.ready) {
      final total = _controller.total;
      if (total > 0) {
        return '第 ${_controller.current} 页 · ${_controller.items.length} / $total 条';
      }
      return '第 ${_controller.current} 页 · ${_controller.items.length} 条';
    }
    return '';
  }

  Widget _buildState(BuildContext context) {
    if (_controller.phase == SearchPhase.loading) {
      return const CatalogSkeleton();
    }
    if (_controller.phase == SearchPhase.failed) {
      return CatalogMessageState(
        title: _controller.error ?? '搜索失败',
        message: _controller.errorDetail ?? '本地服务没有返回结果。可以重试，或稍后再试。',
        actions: <Widget>[
          CatalogAction(
            label: '重试',
            primary: true,
            onPressed: () => unawaited(_controller.retry()),
          ),
        ],
      );
    }
    if (!_controller.sourcesLoading &&
        _controller.sources.isEmpty &&
        _controller.type != WorkType.anime) {
      return CatalogMessageState(
        title: '${_controller.type.label}还没有配置来源',
        message: '这个类型还没有配置来源。接入对应脚本后，搜索和详情就会直接可用。',
        actions: <Widget>[
          CatalogAction(
            label: '去搜番剧',
            primary: true,
            onPressed: () => unawaited(_controller.changeType(WorkType.anime)),
          ),
        ],
      );
    }
    if (!_controller.hasSearched) {
      return CatalogIdleState(
        hotKeywords: _controller.hotKeywords,
        onSearch: _searchKeyword,
      );
    }
    if (_controller.phase == SearchPhase.empty) {
      final tag = _controller.tag;
      return CatalogMessageState(
        title: tag != null
            ? '没有找到标签“$tag”的番剧'
            : '没有找到“${_controller.keyword}”相关的${_controller.type.label}',
        message: tag != null
            ? '这个标签可能没有对应作品，或当前 Bangumi 镜像缺少标签数据。换一个标签，或清除标签后按关键字搜索。'
            : (_controller.selectedSource == null
                  ? '关键词可能太具体，或作品只有别名。换个说法再试一次。'
                  : '当前只在这个来源里搜索。可以切回全部来源，或换个关键词。'),
        actions: <Widget>[
          if (_controller.selectedSource != null)
            CatalogAction(
              label: '搜全部来源',
              onPressed: () => unawaited(_controller.selectSource(null)),
            ),
          CatalogAction(
            label: tag != null ? '清除标签' : '换关键词',
            primary: true,
            onPressed: tag != null
                ? _clearTag
                : () {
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
    if (_controller.phase == SearchPhase.ready) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          LayoutBuilder(
            builder: (context, constraints) {
              // 封面主导的海报网格：按最小 150 的格子宽度推列数，最多 6 列。
              // 固定列数会让 1440 窗口只剩三列、每列塞不满，封面反而显小。
              final columns = ((constraints.maxWidth + 24) / (150 + 24))
                  .floor()
                  .clamp(2, 6);
              const spacing = 24.0;
              final itemWidth =
                  (constraints.maxWidth - spacing * (columns - 1)) / columns;
              return Wrap(
                spacing: spacing,
                runSpacing: 30,
                children: <Widget>[
                  for (var i = 0; i < _controller.items.length; i++)
                    SizedBox(
                      width: itemWidth,
                      child: CatalogResultRow(
                        number:
                            (_controller.current - 1) *
                                CatalogSearchController.pageSize +
                            i +
                            1,
                        item: _controller.items[i],
                        onTap: () => _openDetail(_controller.items[i]),
                      ),
                    ),
                ],
              );
            },
          ),
          const SizedBox(height: 14),
          _Pager(
            current: _controller.current,
            hasPrevious: _controller.hasPrevious,
            hasNext: _controller.hasNext,
            onPrevious: () => unawaited(_controller.previousPage()),
            onNext: () => unawaited(_controller.nextPage()),
          ),
          const SizedBox(height: 22),
          Text(
            '数据来自本地已启用的聚合来源；点任意一格查看详情和播放源。',
            style: Theme.of(context).textTheme.labelSmall,
          ),
        ],
      );
    }
    return const SizedBox.shrink();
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

/// 当前生效的标签筛选。标题里已经写明是按标签搜索，这里再给一个可移除的入口。
class _ActiveTagChip extends StatelessWidget {
  const _ActiveTagChip({required this.tag, required this.onClear});

  final String tag;
  final VoidCallback onClear;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Row(
      mainAxisSize: MainAxisSize.min,
      children: <Widget>[
        Text('标签', style: textTheme.labelSmall),
        const SizedBox(width: 8),
        Container(
          padding: const EdgeInsets.fromLTRB(10, 5, 5, 5),
          decoration: BoxDecoration(
            color: colors.accent.withValues(alpha: 0.08),
            borderRadius: NexusRadii.sm,
            border: Border.all(color: colors.accent.withValues(alpha: 0.35)),
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              Text(
                tag,
                style: textTheme.bodySmall?.copyWith(
                  fontSize: 12.5,
                  color: colors.accent,
                ),
              ),
              const SizedBox(width: 4),
              Semantics(
                button: true,
                label: '清除标签 $tag',
                child: InkWell(
                  onTap: onClear,
                  borderRadius: NexusRadii.sm,
                  child: Padding(
                    padding: const EdgeInsets.all(3),
                    child: Icon(
                      Icons.close,
                      size: 13,
                      color: colors.accent.withValues(alpha: 0.8),
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }
}
