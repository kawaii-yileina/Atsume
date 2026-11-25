import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/image/nexus_image.dart';
import '../../core/platform/external_links.dart';
import '../../core/settings/app_settings.dart';
import '../../design/tokens.dart';
import '../catalog/model/work_models.dart';
import '../catalog/widgets/catalog_states.dart';
import '../catalog/work_detail_page.dart';
import '../favorites/model/favorite_status.dart';
import '../favorites/widgets/favorite_menu_button.dart';
import '../gallery/gallery_detail_page.dart';
import '../gallery/model/gallery_models.dart';
import '../settings/download_settings_dialog.dart';
import '../shared/site_top_bar.dart';
import 'controller/mine_controller.dart';
import 'data/download_scanner.dart';
import 'data/mine_repository.dart';
import 'model/content_category.dart';
import 'model/mine_models.dart';

/// 「我的」页：收藏（想看 / 在看 / 看过）、观看记录与下载目录。
///
/// 收藏和观看记录都来自本地后端，下载直接读磁盘目录；
/// 页面不维护第二份数据，避免和真实文件、数据库对不上。
class MinePage extends ConsumerStatefulWidget {
  const MinePage({super.key, this.onNavigate, this.scanner});

  final ValueChanged<SiteSection>? onNavigate;

  /// 下载目录扫描器；测试时替换成固定数据，避免依赖真实磁盘。
  final DownloadScanner? scanner;

  @override
  ConsumerState<MinePage> createState() => _MinePageState();
}

class _MinePageState extends ConsumerState<MinePage> {
  late final MineController _controller;

  @override
  void initState() {
    super.initState();
    final settings = ref.read(appSettingsProvider);
    _controller = MineController(
      repository: ref.read(mineRepositoryProvider),
      scanner: widget.scanner ?? const DownloadScanner(),
      downloadRoot: settings.downloadDir,
    );
    unawaited(_controller.initialize());
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  void _openFavorite(FavoriteEntry entry) {
    if (entry.isGallery) {
      Navigator.of(context).push<void>(
        MaterialPageRoute<void>(
          builder: (context) => GalleryDetailPage(
            entry: GalleryEntry(
              kind: entry.contentType == 'album' ? 'gallery' : 'image',
              title: entry.title,
              url: entry.contentKey,
              galleryUrl: entry.detailUrl.isNotEmpty
                  ? entry.detailUrl
                  : entry.contentKey,
              thumbUrl: entry.coverUrl,
              tags: entry.tags,
              sourceName: entry.source,
            ),
          ),
        ),
      );
      return;
    }
    final type = WorkType.values
        .where((item) => item.value == entry.contentType)
        .firstOrNull;
    if (type != null) {
      Navigator.of(context).push<void>(
        MaterialPageRoute<void>(
          builder: (context) => WorkDetailPage(
            onNavigate: widget.onNavigate,
            item: WorkItem(
              contentType: entry.contentType,
              title: entry.title,
              coverUrl: entry.coverUrl,
              sourceName: entry.source,
              sourceUrl: entry.contentKey,
              detailUrl: entry.detailUrl.isNotEmpty
                  ? entry.detailUrl
                  : entry.contentKey,
            ),
          ),
        ),
      );
      return;
    }
    unawaited(
      _openExternal(
        entry.detailUrl.isNotEmpty ? entry.detailUrl : entry.contentKey,
      ),
    );
  }

  void _openProgress(ProgressEntry entry) {
    final type = WorkType.values
        .where((item) => item.value == entry.contentType)
        .firstOrNull;
    if (type == null) {
      unawaited(_openExternal(entry.detailUrl));
      return;
    }
    Navigator.of(context).push<void>(
      MaterialPageRoute<void>(
        builder: (context) => WorkDetailPage(
          onNavigate: widget.onNavigate,
          item: WorkItem(
            contentType: entry.contentType,
            title: entry.title,
            coverUrl: entry.coverUrl,
            sourceName: entry.sourceName,
            detailUrl: entry.detailUrl.isNotEmpty
                ? entry.detailUrl
                : entry.contentKey,
          ),
        ),
      ),
    );
  }

  Future<void> _openExternal(String url) async {
    final opened = await openExternalUrl(url);
    if (!opened && mounted) {
      _showMessage('无法打开链接，请检查地址是否完整。');
    }
  }

  Future<void> _openFolder(String path) async {
    final opened = await openDirectory(path);
    if (!opened && mounted) {
      _showMessage('目录不存在或无法打开，可能已经被移动。');
    }
  }

  Future<void> _confirmDeleteProgress(ProgressEntry entry) async {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        backgroundColor: colors.panel,
        shape: const RoundedRectangleBorder(borderRadius: NexusRadii.lg),
        title: const Text('删除这条记录？'),
        content: Text('只会移除「${entry.title}」的观看记录，不会删除作品、收藏或下载的文件。'),
        actions: <Widget>[
          TextButton(
            onPressed: () => Navigator.of(context).pop(false),
            child: const Text('保留'),
          ),
          TextButton(
            onPressed: () => Navigator.of(context).pop(true),
            style: TextButton.styleFrom(foregroundColor: colors.danger),
            child: const Text('删除记录'),
          ),
        ],
      ),
    );
    if (confirmed != true) {
      return;
    }
    try {
      await _controller.deleteProgress(entry);
    } catch (_) {
      if (mounted) {
        _showMessage(_controller.progressError ?? '删除失败，请稍后重试。');
      }
    }
  }

  Future<void> _changeDownloadDir() async {
    await showDownloadSettingsDialog(context);
    if (!mounted) {
      return;
    }
    final settings = ref.read(appSettingsProvider);
    await _controller.updateDownloadRoot(settings.downloadDir);
  }

  void _showMessage(String message) {
    if (!mounted) {
      return;
    }
    final colors = Theme.of(context).extension<NexusColors>()!;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(message), width: 360, backgroundColor: colors.ink),
    );
  }

  @override
  Widget build(BuildContext context) {
    // 设置对话框里改过下载目录后，切回「下载」分区时自动刷新。
    ref.listen(appSettingsProvider, (previous, next) {
      if (previous?.downloadDir != next.downloadDir) {
        unawaited(_controller.updateDownloadRoot(next.downloadDir));
      }
    });

    return Scaffold(
      body: Column(
        children: <Widget>[
          SiteTopBar(active: SiteSection.mine, onNavigate: widget.onNavigate),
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
    return SingleChildScrollView(
      padding: const EdgeInsets.fromLTRB(40, 34, 40, 60),
      child: Align(
        alignment: Alignment.topCenter,
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 1400),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              _SectionRail(
                section: _controller.section,
                onSelected: (section) =>
                    unawaited(_controller.switchSection(section)),
              ),
              const SizedBox(width: 44),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    _SectionHeader(
                      title: _headerTitle(),
                      count: _headerCount(),
                    ),
                    const SizedBox(height: 16),
                    _buildSection(context),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  String _headerTitle() {
    return switch (_controller.section) {
      MineSection.favorites => '收藏 · ${_controller.favoriteStatus.label}',
      MineSection.progress => '观看记录',
      MineSection.downloads => '下载',
    };
  }

  String _headerCount() {
    return switch (_controller.section) {
      MineSection.favorites =>
        _controller.favoritePhase == MinePhase.ready
            ? '${_controller.favoriteTotal} 部'
            : '',
      MineSection.progress =>
        _controller.progressPhase == MinePhase.ready
            ? '${_controller.progressTotal} 条'
            : '',
      MineSection.downloads =>
        _controller.downloadPhase == MinePhase.ready
            ? '${_controller.downloads.length} 个文件夹'
            : '',
    };
  }

  Widget _buildSection(BuildContext context) {
    return switch (_controller.section) {
      MineSection.favorites => _buildFavorites(context),
      MineSection.progress => _buildProgress(context),
      MineSection.downloads => _buildDownloads(context),
    };
  }

  Widget _buildFavorites(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Expanded(
              child: Wrap(
                spacing: 8,
                runSpacing: 8,
                children: <Widget>[
                  for (final status in FavoriteStatus.values)
                    _StatusChip(
                      status: status,
                      selected: _controller.favoriteStatus == status,
                      onTap: () => unawaited(
                        _controller.switchFavoriteStatus(status),
                      ),
                    ),
                ],
              ),
            ),
            const SizedBox(width: 12),
            _CategoryMenu(
              category: _controller.favoriteCategory,
              onSelected: (category) =>
                  unawaited(_controller.switchFavoriteCategory(category)),
            ),
          ],
        ),
        const SizedBox(height: 18),
        if (_controller.favoritePhase == MinePhase.loading)
          const Padding(
            padding: EdgeInsets.only(top: 40),
            child: Center(child: CircularProgressIndicator(strokeWidth: 1.6)),
          )
        else if (_controller.favoritePhase == MinePhase.failed)
          CatalogMessageState(
            title: _controller.favoriteError ?? '收藏读取失败',
            message: '本地服务没有返回收藏数据，可以重试，或先确认后端已启动。',
            actions: <Widget>[
              CatalogAction(
                label: '重试',
                primary: true,
                onPressed: () => unawaited(_controller.reloadFavorites()),
              ),
            ],
          )
        else if (_controller.favorites.isEmpty)
          CatalogMessageState(
            title: _emptyFavoriteTitle(),
            message: '在作品详情或图库点收藏，选择想看、在看或看过，之后会出现在这里。'
                '也可以换一个分类看看。',
            actions: <Widget>[
              CatalogAction(
                label: '去索引页',
                onPressed: () => widget.onNavigate?.call(SiteSection.catalog),
              ),
              CatalogAction(
                label: '去图库',
                onPressed: () => widget.onNavigate?.call(SiteSection.gallery),
              ),
            ],
          )
        else
          LayoutBuilder(
            builder: (context, constraints) {
              final columns = (constraints.maxWidth / 180).floor().clamp(2, 6);
              const spacing = 24.0;
              final itemWidth =
                  (constraints.maxWidth - (columns - 1) * spacing) / columns;
              final itemHeight = itemWidth * 4 / 3 + 76;
              return Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  GridView.builder(
                    shrinkWrap: true,
                    physics: const NeverScrollableScrollPhysics(),
                    itemCount: _controller.favorites.length,
                    gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                      crossAxisCount: columns,
                      crossAxisSpacing: spacing,
                      mainAxisSpacing: 28,
                      mainAxisExtent: itemHeight,
                    ),
                    itemBuilder: (context, index) {
                      final entry = _controller.favorites[index];
                      return _FavoriteTile(
                        entry: entry,
                        onTap: () => _openFavorite(entry),
                        onFavoriteChanged: (status) =>
                            _controller.onFavoriteChanged(entry, status),
                      );
                    },
                  ),
                  if (_controller.favoriteHasNext) ...<Widget>[
                    const SizedBox(height: 22),
                    Align(
                      alignment: Alignment.centerLeft,
                      child: OutlinedButton(
                        onPressed: _controller.favoriteLoadingMore
                            ? null
                            : () => unawaited(_controller.loadMoreFavorites()),
                        child: Text(
                          _controller.favoriteLoadingMore ? '加载中…' : '加载更多',
                        ),
                      ),
                    ),
                  ],
                  if (_controller.favoriteError != null) ...<Widget>[
                    const SizedBox(height: 12),
                    Text(
                      _controller.favoriteError!,
                      style: textTheme.bodySmall?.copyWith(
                        color: colors.danger,
                      ),
                    ),
                  ],
                ],
              );
            },
          ),
      ],
    );
  }

  String _emptyFavoriteTitle() {
    final status = _controller.favoriteStatus.label;
    final category = _controller.favoriteCategory;
    return category.isAll
        ? '「$status」里还没有内容'
        : '「$status · ${category.label}」里还没有内容';
  }

  Widget _buildProgress(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Align(
          alignment: Alignment.centerRight,
          child: _CategoryMenu(
            category: _controller.progressCategory,
            onSelected: (category) =>
                unawaited(_controller.switchProgressCategory(category)),
          ),
        ),
        const SizedBox(height: 8),
        _buildProgressBody(context),
      ],
    );
  }

  Widget _buildProgressBody(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;

    if (_controller.progressPhase == MinePhase.loading) {
      return const Padding(
        padding: EdgeInsets.only(top: 40),
        child: Center(child: CircularProgressIndicator(strokeWidth: 1.6)),
      );
    }
    if (_controller.progressPhase == MinePhase.failed) {
      return CatalogMessageState(
        title: _controller.progressError ?? '观看记录读取失败',
        message: '本地服务没有返回观看记录，可以重试。',
        actions: <Widget>[
          CatalogAction(
            label: '重试',
            primary: true,
            onPressed: () => unawaited(_controller.reloadProgress()),
          ),
        ],
      );
    }
    if (_controller.progress.isEmpty) {
      final category = _controller.progressCategory;
      return CatalogMessageState(
        title: category.isAll
            ? '还没有观看记录'
            : '「${category.label}」里还没有观看记录',
        message: '在剧场播放影视或番剧后，看到第几集会记录在这里，方便之后继续看。',
        actions: <Widget>[
          CatalogAction(
            label: '去索引页',
            onPressed: () => widget.onNavigate?.call(SiteSection.catalog),
          ),
        ],
      );
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        for (final entry in _controller.progress)
          _ProgressRow(
            entry: entry,
            onOpen: () => _openProgress(entry),
            onDelete: () => unawaited(_confirmDeleteProgress(entry)),
          ),
        if (_controller.progressHasNext) ...<Widget>[
          const SizedBox(height: 14),
          OutlinedButton(
            onPressed: _controller.progressLoadingMore
                ? null
                : () => unawaited(_controller.loadMoreProgress()),
            child: Text(_controller.progressLoadingMore ? '加载中…' : '加载更多'),
          ),
        ],
        if (_controller.progressError != null) ...<Widget>[
          const SizedBox(height: 10),
          Text(
            _controller.progressError!,
            style: Theme.of(context).textTheme.bodySmall
                ?.copyWith(color: colors.danger),
          ),
        ],
      ],
    );
  }

  Widget _buildDownloads(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Container(
          width: double.infinity,
          padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
          decoration: BoxDecoration(
            color: colors.panel,
            border: Border.all(color: colors.hairline),
            borderRadius: NexusRadii.md,
          ),
          child: Row(
            children: <Widget>[
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text('下载目录', style: textTheme.labelSmall),
                    const SizedBox(height: 4),
                    SelectableText(
                      _controller.downloadRoot,
                      maxLines: 2,
                      style: textTheme.bodySmall?.copyWith(
                        fontFamily: NexusFonts.mono,
                        fontSize: 11.5,
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 16),
              OutlinedButton(
                onPressed: () =>
                    unawaited(_openFolder(_controller.downloadRoot)),
                child: const Text('打开目录'),
              ),
              const SizedBox(width: 8),
              OutlinedButton(
                onPressed: _changeDownloadDir,
                child: const Text('修改目录'),
              ),
              const SizedBox(width: 8),
              TextButton(
                onPressed: () => unawaited(_controller.reloadDownloads()),
                child: const Text('刷新'),
              ),
            ],
          ),
        ),
        const SizedBox(height: 18),
        if (_controller.downloadPhase == MinePhase.loading)
          const Padding(
            padding: EdgeInsets.only(top: 20),
            child: Center(child: CircularProgressIndicator(strokeWidth: 1.6)),
          )
        else if (_controller.downloadPhase == MinePhase.failed)
          CatalogMessageState(
            title: _controller.downloadError ?? '下载目录读取失败',
            message: '目录可能不存在或没有读取权限，可以在设置里换一个位置。',
            actions: <Widget>[
              CatalogAction(
                label: '重试',
                primary: true,
                onPressed: () => unawaited(_controller.reloadDownloads()),
              ),
            ],
          )
        else if (_controller.downloads.isEmpty)
          const CatalogMessageState(
            title: '下载目录还是空的',
            message: '在图集详情页点下载，图片和能直接保存的视频会按作品名建文件夹放在这里。',
          )
        else
          Column(
            children: <Widget>[
              for (final folder in _controller.downloads)
                _DownloadRow(
                  folder: folder,
                  onOpen: () => unawaited(_openFolder(folder.path)),
                ),
            ],
          ),
      ],
    );
  }
}

/// 左侧分区导航，沿用索引页筛选栏的软胶囊选中态。
class _SectionRail extends StatelessWidget {
  const _SectionRail({required this.section, required this.onSelected});

  final MineSection section;
  final ValueChanged<MineSection> onSelected;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return SizedBox(
      width: 176,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text('我的', style: textTheme.labelSmall),
          const SizedBox(height: 8),
          for (final item in MineSection.values)
            InkWell(
              onTap: () => onSelected(item),
              hoverColor: colors.hairline.withValues(alpha: 0.45),
              borderRadius: NexusRadii.md,
              child: AnimatedContainer(
                duration: NexusDurations.fast,
                width: double.infinity,
                padding: const EdgeInsets.symmetric(
                  horizontal: 10,
                  vertical: 7,
                ),
                decoration: BoxDecoration(
                  color: item == section
                      ? colors.accent.withValues(alpha: 0.10)
                      : Colors.transparent,
                  borderRadius: NexusRadii.md,
                ),
                child: Text(
                  item.label,
                  style: textTheme.bodyMedium?.copyWith(
                    fontSize: 12.5,
                    color: item == section ? colors.accent : colors.muted,
                  ),
                ),
              ),
            ),
          const SizedBox(height: 22),
          Container(height: 1, color: colors.hairline),
          const SizedBox(height: 16),
          Text(
            '收藏按 Kazumi 的方式分为想看、在看、看过；\n状态右侧的下拉可按内容类型筛选。',
            style: textTheme.bodySmall?.copyWith(fontSize: 11.5),
          ),
        ],
      ),
    );
  }
}

class _SectionHeader extends StatelessWidget {
  const _SectionHeader({required this.title, required this.count});

  final String title;
  final String count;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      padding: const EdgeInsets.only(bottom: 8),
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: colors.ink)),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.end,
        children: <Widget>[
          Expanded(
            child: Text(
              title,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: textTheme.displaySmall?.copyWith(
                fontSize: 20,
                height: 1.3,
              ),
            ),
          ),
          const SizedBox(width: 16),
          Text(count, style: textTheme.labelSmall),
        ],
      ),
    );
  }
}

class _StatusChip extends StatelessWidget {
  const _StatusChip({
    required this.status,
    required this.selected,
    required this.onTap,
  });

  final FavoriteStatus status;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return InkWell(
      onTap: onTap,
      borderRadius: NexusRadii.pill,
      child: AnimatedContainer(
        duration: NexusDurations.fast,
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 7),
        decoration: BoxDecoration(
          color: selected ? colors.accent : colors.panel,
          border: Border.all(color: selected ? colors.accent : colors.hairline),
          borderRadius: NexusRadii.pill,
        ),
        child: Text(
          status.label,
          style: textTheme.bodySmall?.copyWith(
            fontSize: 12.5,
            color: selected ? colors.onAccent : colors.ink,
          ),
        ),
      ),
    );
  }
}

class _CategoryMenu extends StatefulWidget {
  const _CategoryMenu({required this.category, required this.onSelected});

  final ContentCategory category;
  final ValueChanged<ContentCategory> onSelected;

  @override
  State<_CategoryMenu> createState() => _CategoryMenuState();
}

/// 内容类型筛选：和收藏状态胶囊同一行，选中后立即重新查询。
///
/// 用 [MenuAnchor] 而不是 [PopupMenuButton]，和收藏菜单、索引页筛选的
/// 交互与视觉保持一致。
class _CategoryMenuState extends State<_CategoryMenu> {
  final MenuController _menu = MenuController();

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return MenuAnchor(
      controller: _menu,
      alignmentOffset: const Offset(0, 6),
      style: MenuStyle(
        backgroundColor: WidgetStatePropertyAll<Color>(colors.panel),
        elevation: const WidgetStatePropertyAll<double>(6),
        padding: const WidgetStatePropertyAll<EdgeInsets>(
          EdgeInsets.symmetric(vertical: 6),
        ),
        shape: const WidgetStatePropertyAll<OutlinedBorder>(
          RoundedRectangleBorder(borderRadius: NexusRadii.md),
        ),
        side: WidgetStatePropertyAll<BorderSide>(
          BorderSide(color: colors.hairline),
        ),
      ),
      menuChildren: <Widget>[
        for (final item in ContentCategory.visible)
          MenuItemButton(
            onPressed: () {
              _menu.close();
              widget.onSelected(item);
            },
            leadingIcon: SizedBox(
              width: 16,
              child: item == widget.category
                  ? Icon(Icons.check, size: 16, color: colors.accent)
                  : null,
            ),
            style: MenuItemButton.styleFrom(
              foregroundColor: item == widget.category
                  ? colors.accent
                  : colors.ink,
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 4),
              minimumSize: const Size(140, 38),
              textStyle: textTheme.bodyMedium?.copyWith(fontSize: 13),
            ),
            child: Text(item.menuLabel),
          ),
      ],
      child: Tooltip(
        message: '按内容类型筛选',
        child: InkWell(
          onTap: () => _menu.isOpen ? _menu.close() : _menu.open(),
          borderRadius: NexusRadii.pill,
          child: Container(
            height: 32,
            padding: const EdgeInsets.symmetric(horizontal: 14),
            decoration: BoxDecoration(
              color: colors.panel,
              border: Border.all(color: colors.hairline),
              borderRadius: NexusRadii.pill,
            ),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                Text(
                  widget.category.menuLabel,
                  style: textTheme.bodySmall?.copyWith(
                    fontSize: 12.5,
                    color: colors.ink,
                  ),
                ),
                const SizedBox(width: 6),
                Icon(Icons.expand_more, size: 16, color: colors.muted),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _FavoriteTile extends StatefulWidget {
  const _FavoriteTile({
    required this.entry,
    required this.onTap,
    required this.onFavoriteChanged,
  });

  final FavoriteEntry entry;
  final VoidCallback onTap;
  final ValueChanged<FavoriteStatus?> onFavoriteChanged;

  @override
  State<_FavoriteTile> createState() => _FavoriteTileState();
}

class _FavoriteTileState extends State<_FavoriteTile> {
  bool _hovered = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final entry = widget.entry;
    final meta = <String>[
      entry.typeLabel,
      if (entry.source.isNotEmpty) entry.source,
    ];

    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => setState(() => _hovered = true),
      onExit: (_) => setState(() => _hovered = false),
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: widget.onTap,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            AnimatedContainer(
              duration: NexusDurations.base,
              curve: Curves.easeOut,
              decoration: BoxDecoration(
                borderRadius: NexusRadii.md,
                border: Border.all(
                  color: _hovered ? colors.accent : colors.hairline,
                ),
              ),
              clipBehavior: Clip.antiAlias,
              child: AspectRatio(
                aspectRatio: 3 / 4,
                child: Stack(
                  fit: StackFit.expand,
                  children: <Widget>[
                    _FavoriteCover(entry: entry),
                    Positioned(
                      right: 8,
                      top: 8,
                      child: FavoriteMenuButton(
                        contentType: entry.contentType,
                        contentKey: entry.contentKey,
                        source: entry.source,
                        title: entry.title,
                        coverUrl: entry.coverUrl,
                        detailUrl: entry.detailUrl,
                        tags: entry.tags,
                        favorited: true,
                        status: entry.status,
                        compact: true,
                        onChanged: widget.onFavoriteChanged,
                      ),
                    ),
                  ],
                ),
              ),
            ),
            const SizedBox(height: 10),
            Text(
              entry.title.isEmpty ? '未命名' : entry.title,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: textTheme.titleMedium?.copyWith(
                fontSize: 15,
                height: 1.4,
                fontWeight: FontWeight.w500,
                color: _hovered
                    ? colors.ink
                    : colors.ink.withValues(alpha: 0.9),
              ),
            ),
            const SizedBox(height: 5),
            Text(
              meta.join(' · '),
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: textTheme.labelMedium?.copyWith(
                fontSize: 11.5,
                letterSpacing: 0.3,
                color: colors.muted,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _FavoriteCover extends StatelessWidget {
  const _FavoriteCover({required this.entry});

  final FavoriteEntry entry;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final fallback = Container(
      color: colors.panel,
      alignment: Alignment.center,
      child: Text(entry.typeLabel, style: textTheme.labelSmall),
    );

    if (entry.coverUrl.isEmpty) {
      return fallback;
    }
    return NexusImage(
      entry.coverUrl,
      placeholder: fallback,
      errorWidget: fallback,
    );
  }
}

class _ProgressRow extends StatefulWidget {
  const _ProgressRow({
    required this.entry,
    required this.onOpen,
    required this.onDelete,
  });

  final ProgressEntry entry;
  final VoidCallback onOpen;
  final VoidCallback onDelete;

  @override
  State<_ProgressRow> createState() => _ProgressRowState();
}

class _ProgressRowState extends State<_ProgressRow> {
  bool _hovered = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final entry = widget.entry;
    final meta = <String>[
      entry.typeLabel,
      if (entry.unitLabel.isNotEmpty) entry.unitLabel,
      if (entry.sourceName.isNotEmpty) entry.sourceName,
    ];
    final progressText = _progressText(entry);

    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => setState(() => _hovered = true),
      onExit: (_) => setState(() => _hovered = false),
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: widget.onOpen,
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 12),
          decoration: BoxDecoration(
            border: Border(bottom: BorderSide(color: colors.hairline)),
          ),
          child: Row(
            children: <Widget>[
              ClipRRect(
                borderRadius: NexusRadii.sm,
                child: SizedBox(
                  width: 62,
                  height: 84,
                  child: _CoverThumb(
                    url: entry.coverUrl,
                    label: entry.typeLabel,
                  ),
                ),
              ),
              const SizedBox(width: 16),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      entry.title.isEmpty ? '未命名作品' : entry.title,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.titleMedium?.copyWith(
                        fontSize: 15,
                        color: _hovered ? colors.accent : colors.ink,
                      ),
                    ),
                    const SizedBox(height: 6),
                    Text(
                      meta.join(' · '),
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.labelMedium?.copyWith(
                        fontSize: 11.5,
                        color: colors.muted,
                      ),
                    ),
                    if (progressText.isNotEmpty) ...<Widget>[
                      const SizedBox(height: 8),
                      Row(
                        children: <Widget>[
                          SizedBox(
                            width: 160,
                            child: ClipRRect(
                              borderRadius: NexusRadii.pill,
                              child: LinearProgressIndicator(
                                value: _progressValue(entry),
                                minHeight: 3,
                                backgroundColor: colors.hairline,
                                valueColor: AlwaysStoppedAnimation<Color>(
                                  colors.accent,
                                ),
                              ),
                            ),
                          ),
                          const SizedBox(width: 10),
                          Text(
                            progressText,
                            style: textTheme.labelMedium?.copyWith(
                              fontSize: 10.5,
                              color: colors.muted,
                            ),
                          ),
                        ],
                      ),
                    ],
                  ],
                ),
              ),
              const SizedBox(width: 16),
              Text(
                _formatTime(entry.updateTime),
                style: textTheme.labelMedium?.copyWith(
                  fontSize: 10.5,
                  color: colors.muted,
                ),
              ),
              const SizedBox(width: 12),
              IconButton(
                onPressed: widget.onDelete,
                tooltip: '删除这条记录',
                icon: Icon(Icons.delete_outline, size: 18, color: colors.muted),
                style: IconButton.styleFrom(
                  shape: const RoundedRectangleBorder(
                    borderRadius: NexusRadii.sm,
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  String _progressText(ProgressEntry entry) {
    final position = entry.positionSeconds;
    final duration = entry.durationSeconds;
    if (position == null || position <= 0) {
      return '';
    }
    final left = _formatDuration(position);
    if (duration == null || duration <= 0) {
      return '看到 $left';
    }
    return '看到 $left / ${_formatDuration(duration)}';
  }

  double? _progressValue(ProgressEntry entry) {
    final position = entry.positionSeconds;
    final duration = entry.durationSeconds;
    if (position == null || duration == null || duration <= 0) {
      return null;
    }
    return (position / duration).clamp(0.0, 1.0);
  }
}

class _DownloadRow extends StatefulWidget {
  const _DownloadRow({required this.folder, required this.onOpen});

  final DownloadFolderEntry folder;
  final VoidCallback onOpen;

  @override
  State<_DownloadRow> createState() => _DownloadRowState();
}

class _DownloadRowState extends State<_DownloadRow> {
  bool _hovered = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final folder = widget.folder;
    final meta = <String>[
      '${folder.fileCount} 个文件',
      _formatBytes(folder.totalBytes),
      if (folder.modifiedAt != null) '更新于 ${_formatDate(folder.modifiedAt!)}',
    ];

    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => setState(() => _hovered = true),
      onExit: (_) => setState(() => _hovered = false),
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: widget.onOpen,
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 12, horizontal: 4),
          decoration: BoxDecoration(
            border: Border(bottom: BorderSide(color: colors.hairline)),
          ),
          child: Row(
            children: <Widget>[
              Container(
                width: 40,
                height: 40,
                decoration: BoxDecoration(
                  color: colors.panel,
                  border: Border.all(color: colors.hairline),
                  borderRadius: NexusRadii.sm,
                ),
                alignment: Alignment.center,
                child: Icon(
                  Icons.folder_outlined,
                  size: 20,
                  color: _hovered ? colors.accent : colors.muted,
                ),
              ),
              const SizedBox(width: 14),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      folder.name,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.bodyMedium?.copyWith(
                        fontSize: 14,
                        color: _hovered ? colors.accent : colors.ink,
                      ),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      meta.join(' · '),
                      style: textTheme.labelMedium?.copyWith(
                        fontSize: 11,
                        color: colors.muted,
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 16),
              Icon(Icons.open_in_new, size: 15, color: colors.muted),
            ],
          ),
        ),
      ),
    );
  }
}

class _CoverThumb extends StatelessWidget {
  const _CoverThumb({required this.url, required this.label});

  final String url;
  final String label;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final fallback = Container(
      color: colors.panel,
      alignment: Alignment.center,
      child: Text(label, style: textTheme.labelSmall),
    );
    if (url.isEmpty) {
      return fallback;
    }
    return NexusImage(
      url,
      placeholder: fallback,
      errorWidget: fallback,
    );
  }
}

String _formatDuration(int seconds) {
  final duration = Duration(seconds: seconds);
  final hours = duration.inHours;
  final minutes = duration.inMinutes.remainder(60);
  final secs = duration.inSeconds.remainder(60);
  final mm = minutes.toString().padLeft(2, '0');
  final ss = secs.toString().padLeft(2, '0');
  return hours > 0 ? '$hours:$mm:$ss' : '$minutes:$ss';
}

String _formatBytes(int bytes) {
  if (bytes < 1024) {
    return '$bytes B';
  }
  final kb = bytes / 1024;
  if (kb < 1024) {
    return '${kb.toStringAsFixed(0)} KB';
  }
  final mb = kb / 1024;
  if (mb < 1024) {
    return '${mb.toStringAsFixed(1)} MB';
  }
  return '${(mb / 1024).toStringAsFixed(2)} GB';
}

String _formatDate(DateTime time) {
  final month = time.month.toString().padLeft(2, '0');
  final day = time.day.toString().padLeft(2, '0');
  final hour = time.hour.toString().padLeft(2, '0');
  final minute = time.minute.toString().padLeft(2, '0');
  return '$month-$day $hour:$minute';
}

String _formatTime(String raw) {
  if (raw.isEmpty) {
    return '';
  }
  final parsed = DateTime.tryParse(raw);
  if (parsed == null) {
    return raw;
  }
  return _formatDate(parsed.toLocal());
}
