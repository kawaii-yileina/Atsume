import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/platform/external_links.dart';
import '../../core/settings/app_settings.dart';
import '../../design/tokens.dart';
import '../catalog/model/work_models.dart';
import '../catalog/widgets/catalog_states.dart';
import '../catalog/work_detail_page.dart';
import '../favorites/model/favorite_status.dart';
import '../gallery/gallery_detail_page.dart';
import '../gallery/model/gallery_models.dart';
import '../settings/download_settings_dialog.dart';
import '../shared/site_top_bar.dart';
import 'controller/mine_controller.dart';
import 'data/download_scanner.dart';
import 'data/mine_repository.dart';
import 'widgets/mine_category_menu.dart';
import 'widgets/mine_download_row.dart';
import 'widgets/mine_favorite_tile.dart';
import 'widgets/mine_navigation.dart';
import 'widgets/mine_progress_row.dart';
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
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        backgroundColor: colors.panel,
        shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.lg),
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
    final colors = Theme.of(context).extension<AtsumeColors>()!;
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
              MineSectionRail(
                section: _controller.section,
                onSelected: (section) =>
                    unawaited(_controller.switchSection(section)),
              ),
              const SizedBox(width: 44),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    MineSectionHeader(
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
    final colors = Theme.of(context).extension<AtsumeColors>()!;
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
                    MineStatusChip(
                      status: status,
                      selected: _controller.favoriteStatus == status,
                      onTap: () =>
                          unawaited(_controller.switchFavoriteStatus(status)),
                    ),
                ],
              ),
            ),
            const SizedBox(width: 12),
            MineCategoryMenu(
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
            message:
                '在作品详情或图库点收藏，选择想看、在看或看过，之后会出现在这里。'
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
                      return MineFavoriteTile(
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
          child: MineCategoryMenu(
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
    final colors = Theme.of(context).extension<AtsumeColors>()!;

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
        title: category.isAll ? '还没有观看记录' : '「${category.label}」里还没有观看记录',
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
          MineProgressRow(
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
    final colors = Theme.of(context).extension<AtsumeColors>()!;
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
            borderRadius: AtsumeRadii.md,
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
                        fontFamily: AtsumeFonts.mono,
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
                MineDownloadRow(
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
