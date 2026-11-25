import 'dart:async';
import 'dart:io';

import 'package:file_selector/file_selector.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/image/nexus_image.dart';
import '../../core/settings/app_settings.dart';
import '../../design/tokens.dart';
import '../catalog/data/catalog_repository.dart' show CatalogException;
import '../catalog/widgets/catalog_states.dart';
import '../favorites/widgets/favorite_menu_button.dart';
import '../settings/download_settings_dialog.dart';
import 'controller/gallery_detail_controller.dart';
import 'data/gallery_download_service.dart';
import 'data/gallery_repository.dart';
import 'gallery_video_page.dart';
import 'model/gallery_models.dart';
import 'widgets/gallery_viewer.dart';

/// 图集详情：按上传顺序浏览整组图片或视频。
class GalleryDetailPage extends ConsumerStatefulWidget {
  const GalleryDetailPage({super.key, required this.entry});

  final GalleryEntry entry;

  @override
  ConsumerState<GalleryDetailPage> createState() => _GalleryDetailPageState();
}

class _GalleryDetailPageState extends ConsumerState<GalleryDetailPage> {
  late final GalleryDetailController _controller;
  final GalleryDownloadService _downloads = const GalleryDownloadService();
  bool _favorited = false;

  @override
  void initState() {
    super.initState();
    _controller = GalleryDetailController(
      repository: ref.read(galleryRepositoryProvider),
      entry: widget.entry,
    );
    unawaited(_controller.load());
  }

  /// 第一次下载前确认保存位置；之后沿用设置里的目录。
  Future<String?> _ensureDownloadDirectory() async {
    final settings = ref.read(appSettingsProvider);
    // 设置文件是异步读的，先等它读完，避免把已有自定义目录当成未设置。
    await settings.ready;
    if (!mounted) {
      return null;
    }
    if (settings.downloadDirReady) {
      return settings.downloadDir;
    }
    final choice = await showDialog<String>(
      context: context,
      builder: (context) {
        final colors = Theme.of(context).extension<NexusColors>()!;
        final textTheme = Theme.of(context).textTheme;
        return AlertDialog(
          backgroundColor: colors.panel,
          shape: const RoundedRectangleBorder(borderRadius: NexusRadii.lg),
          title: Text('下载位置', style: textTheme.titleMedium),
          content: SizedBox(
            width: 440,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text('文件默认保存到：', style: textTheme.bodySmall),
                const SizedBox(height: 6),
                SelectableText(
                  settings.defaultDownloadDir,
                  style: textTheme.bodySmall?.copyWith(
                    fontFamily: NexusFonts.mono,
                    fontSize: 11.5,
                  ),
                ),
                const SizedBox(height: 12),
                Text(
                  '可以先用默认目录，也可以现在选一个固定目录；之后可在顶栏设置里修改。',
                  style: textTheme.bodySmall?.copyWith(color: colors.muted),
                ),
              ],
            ),
          ),
          actions: <Widget>[
            TextButton(
              onPressed: () => Navigator.of(context).pop('settings'),
              child: const Text('打开设置'),
            ),
            TextButton(
              onPressed: () => Navigator.of(context).pop('default'),
              child: const Text('使用默认目录'),
            ),
            FilledButton(
              onPressed: () async {
                final path = await getDirectoryPath(
                  initialDirectory: settings.defaultDownloadDir,
                  confirmButtonText: '保存到这里',
                );
                if (path != null) {
                  await settings.setDownloadDir(path);
                  if (context.mounted) {
                    Navigator.of(context).pop(path);
                  }
                }
              },
              child: const Text('选择文件夹'),
            ),
          ],
        );
      },
    );
    if (choice == 'settings') {
      if (mounted) {
        await showDownloadSettingsDialog(context);
      }
      final settings = ref.read(appSettingsProvider);
      if (!settings.hasCustomDownloadDir) {
        if (mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(content: Text('还没有选择下载目录，已取消本次下载'), width: 360),
          );
        }
        return null;
      }
      return settings.downloadDir;
    }
    if (choice == 'default') {
      // 记住一次确认，后续下载不再重复弹窗。
      await settings.confirmDefaultDownloadDir();
      return settings.downloadDir;
    }
    if (choice == null) {
      return null;
    }
    // 用户当场选了文件夹：选择弹窗里已经写入设置，这里直接沿用。
    return settings.downloadDir;
  }

  Future<void> _downloadAllImages() async {
    final detail = _controller.detail;
    if (detail == null || detail.images.isEmpty) {
      return;
    }
    final directory = await _ensureDownloadDirectory();
    if (directory == null || !mounted) {
      return;
    }
    final progress = ValueNotifier<({int done, int total})>((
      done: 0,
      total: detail.images.length,
    ));
    final dialogFuture = showDialog<void>(
      context: context,
      barrierDismissible: false,
      builder: (context) => _DownloadProgressDialog(progress: progress),
    );
    try {
      final folder = await _downloads.downloadImages(
        detail: detail,
        directory: directory,
        onProgress: (done, total) =>
            progress.value = (done: done, total: total),
      );
      if (!mounted) {
        return;
      }
      Navigator.of(context, rootNavigator: true).pop();
      await dialogFuture;
      if (!mounted) {
        return;
      }
      _showDownloadDone(folder, '图片已下载到');
    } catch (error) {
      if (!mounted) {
        return;
      }
      Navigator.of(context, rootNavigator: true).pop();
      await dialogFuture;
      if (!mounted) {
        return;
      }
      _showError(error);
    } finally {
      progress.dispose();
    }
  }

  Future<void> _downloadOneImage(GalleryMedia media, int index) async {
    final directory = await _ensureDownloadDirectory();
    if (directory == null || !mounted) {
      return;
    }
    try {
      final folder = await _downloads.downloadImage(
        media: media,
        directory: directory,
        title: _controller.detail?.title ?? widget.entry.title,
        index: index,
      );
      if (mounted) {
        _showDownloadDone(folder, '图片已下载到');
      }
    } catch (error) {
      if (mounted) {
        _showError(error);
      }
    }
  }

  Future<void> _downloadVideo(GalleryMedia media, int index) async {
    if (!_downloads.isDirectVideo(media)) {
      _showError(
        const GalleryDownloadException(
          '这个视频是源站内嵌播放器，没有可直接保存的文件地址。可以先收藏，再回到源站观看。',
        ),
      );
      return;
    }
    final directory = await _ensureDownloadDirectory();
    if (directory == null || !mounted) {
      return;
    }
    try {
      final folder = await _downloads.downloadVideo(
        media: media,
        directory: directory,
        title: _controller.detail?.title ?? widget.entry.title,
        index: index,
      );
      if (mounted) {
        _showDownloadDone(folder, '视频已下载到');
      }
    } catch (error) {
      if (mounted) {
        _showError(error);
      }
    }
  }

  void _showDownloadDone(String folder, String prefix) {
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text('$prefix：$folder'),
        width: 520,
        action: SnackBarAction(
          label: '打开文件夹',
          onPressed: () => _openFolder(folder),
        ),
      ),
    );
  }

  void _openFolder(String folder) {
    if (!Platform.isWindows) {
      return;
    }
    try {
      unawaited(Process.start('explorer.exe', <String>[folder]));
    } on ProcessException {
      _showError(const GalleryDownloadException('无法打开下载目录'));
    }
  }

  void _showError(Object error) {
    final message = switch (error) {
      GalleryDownloadException() => error.message,
      CatalogException() => error.message,
      FileSystemException() => '无法写入下载目录：${error.message}，请检查目录权限或换一个目录',
      _ => '下载失败：$error',
    };
    ScaffoldMessenger.of(context)
        .showSnackBar(SnackBar(content: Text(message), width: 420));
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  Future<void> _copy(String text, String message) async {
    if (text.isEmpty) {
      return;
    }
    await Clipboard.setData(ClipboardData(text: text));
    if (!mounted) {
      return;
    }
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(message),
        behavior: SnackBarBehavior.floating,
        width: 320,
        backgroundColor: Theme.of(context).extension<NexusColors>()!.ink,
        shape: const RoundedRectangleBorder(borderRadius: NexusRadii.md),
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
          _DetailTopBar(
            title: _controller.detail?.title ?? widget.entry.title,
            sourceName: widget.entry.sourceName,
            favoriteButton: FavoriteMenuButton(
              contentType: widget.entry.favoriteContentType,
              contentKey: widget.entry.favoriteContentKey,
              source: widget.entry.sourceName,
              title: widget.entry.title,
              coverUrl: widget.entry.previewUrl,
              detailUrl: widget.entry.targetUrl,
              tags: widget.entry.tags,
              favorited: _favorited,
              onChanged: (status) {
                if (mounted) {
                  setState(() => _favorited = status != null);
                }
              },
            ),
            onDownload: _controller.detail?.images.isNotEmpty == true
                ? _downloadAllImages
                : null,
            onBack: () => Navigator.of(context).pop(_favorited),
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
    final textTheme = Theme.of(context).textTheme;
    final colors = Theme.of(context).extension<NexusColors>()!;

    if (_controller.phase == GalleryDetailPhase.loading) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(48),
          child: Text('正在解析图集…', style: textTheme.bodySmall),
        ),
      );
    }
    if (_controller.phase == GalleryDetailPhase.failed) {
      return Center(
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 520),
          child: CatalogMessageState(
            title: _controller.error ?? '图集加载失败',
            message: _controller.errorDetail ?? '可以重试，或返回图库换一组。',
            actions: <Widget>[
              CatalogAction(
                label: '重试',
                primary: true,
                onPressed: () => unawaited(_controller.load()),
              ),
              CatalogAction(
                label: '返回图库',
                onPressed: () => Navigator.of(context).pop(),
              ),
            ],
          ),
        ),
      );
    }

    final detail = _controller.detail!;
    final images = detail.images;
    final videos = detail.videos;
    final sourceUrl = detail.sourceUrl.isNotEmpty
        ? detail.sourceUrl
        : widget.entry.targetUrl;

    return SingleChildScrollView(
      padding: const EdgeInsets.fromLTRB(40, 34, 40, 80),
      child: Align(
        alignment: Alignment.topCenter,
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 1040),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                detail.title.isEmpty ? widget.entry.title : detail.title,
                style: textTheme.displaySmall?.copyWith(fontSize: 22),
              ),
              const SizedBox(height: 10),
              Row(
                children: <Widget>[
                  Text(
                    _metaLabel(detail),
                    style: textTheme.labelSmall?.copyWith(fontSize: 10),
                  ),
                  const Spacer(),
                  if (sourceUrl.isNotEmpty)
                    TextButton(
                      onPressed: () => unawaited(_copy(sourceUrl, '原页地址已复制')),
                      style: _textButtonStyle(context),
                      child: const Text('复制原页地址'),
                    ),
                ],
              ),
              const SizedBox(height: 10),
              Container(height: 1, color: colors.ink),
              const SizedBox(height: 26),
              if (videos.isEmpty && images.isEmpty)
                CatalogMessageState(
                  title: '这组图集没有可展示的内容',
                  message: '源站可能只返回了脚本无法识别的结构。可以复制原页地址到浏览器确认。',
                  actions: <Widget>[
                    if (sourceUrl.isNotEmpty)
                      CatalogAction(
                        label: '复制原页地址',
                        primary: true,
                        onPressed: () => unawaited(_copy(sourceUrl, '原页地址已复制')),
                      ),
                  ],
                ),
              // 后端按源站上传顺序返回图片和视频；这里也按原顺序渲染，
              // 不把视频统一提到最前面，避免打乱作者的组织方式。
              ..._buildMediaSequence(context, detail, images),
              if (images.isNotEmpty) ...<Widget>[
                const SizedBox(height: 6),
                Center(
                  child: Text(
                    '已到本图集末尾 · 共 ${images.length} 张',
                    style: textTheme.labelSmall?.copyWith(
                      color: colors.muted,
                      letterSpacing: 1,
                    ),
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }

  List<Widget> _buildMediaSequence(
    BuildContext context,
    GalleryDetail detail,
    List<GalleryMedia> images,
  ) {
    final widgets = <Widget>[];
    var imageIndex = 0;
    var videoIndex = 0;
    for (final media in detail.items) {
      if (media.isVideo) {
        if (media.url.isEmpty) {
          continue;
        }
        final index = videoIndex++;
        widgets.add(
          _VideoPlate(
            media: media,
            directDownload: _downloads.isDirectVideo(media),
            onPlay: () => unawaited(
              Navigator.of(context).push<void>(
                MaterialPageRoute<void>(
                  builder: (context) => GalleryVideoPage(
                    media: media,
                    title: detail.title.isEmpty
                        ? widget.entry.title
                        : detail.title,
                    sourceName: widget.entry.sourceName,
                  ),
                ),
              ),
            ),
            onCopy: () => unawaited(_copy(media.url, '视频页地址已复制')),
            onDownload: () => unawaited(_downloadVideo(media, index)),
          ),
        );
        widgets.add(const SizedBox(height: 24));
        continue;
      }
      if (media.url.isEmpty) {
        continue;
      }
      final index = imageIndex;
      widgets.add(
        _ImagePlate(
          index: index,
          total: images.length,
          media: media,
          onTap: () => unawaited(
            showGalleryViewer(
              context,
              images: images,
              title: detail.title.isEmpty ? widget.entry.title : detail.title,
              initialIndex: index,
            ),
          ),
          onDownload: () => unawaited(_downloadOneImage(media, index)),
        ),
      );
      widgets.add(const SizedBox(height: 28));
      imageIndex++;
    }
    return widgets;
  }

  String _metaLabel(GalleryDetail detail) {
    final parts = <String>[
      if (widget.entry.sourceName.isNotEmpty) widget.entry.sourceName,
      if (detail.images.isNotEmpty) '${detail.images.length} 张',
      if (detail.videos.isNotEmpty) '${detail.videos.length} 条视频',
      if (detail.viewCount != null) '${detail.viewCount} 次浏览',
      if (detail.bookmarkCount != null) '${detail.bookmarkCount} 次收藏',
    ];
    return parts.join(' · ');
  }

  ButtonStyle _textButtonStyle(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    return TextButton.styleFrom(
      foregroundColor: colors.accent,
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
      minimumSize: Size.zero,
      tapTargetSize: MaterialTapTargetSize.shrinkWrap,
      textStyle: textTheme.bodySmall?.copyWith(fontSize: 12),
    );
  }
}

class _ImagePlate extends StatefulWidget {
  const _ImagePlate({
    required this.index,
    required this.total,
    required this.media,
    required this.onTap,
    required this.onDownload,
  });

  final int index;
  final int total;
  final GalleryMedia media;
  final VoidCallback onTap;
  final VoidCallback onDownload;

  @override
  State<_ImagePlate> createState() => _ImagePlateState();
}

class _ImagePlateState extends State<_ImagePlate> {
  bool _hovered = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Padding(
          padding: const EdgeInsets.only(bottom: 6),
          child: Row(
            children: <Widget>[
              Text(
                '${(widget.index + 1).toString().padLeft(2, '0')} / '
                '${widget.total.toString().padLeft(2, '0')}',
                style: textTheme.labelSmall?.copyWith(
                  fontSize: 9.5,
                  letterSpacing: 1.1,
                  color: _hovered ? colors.accent : colors.muted,
                ),
              ),
              const Spacer(),
              if (_hovered)
                InkWell(
                  onTap: widget.onDownload,
                  borderRadius: NexusRadii.sm,
                  child: Padding(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 8,
                      vertical: 3,
                    ),
                    child: Row(
                      children: <Widget>[
                        Icon(
                          Icons.download_outlined,
                          size: 15,
                          color: colors.accent,
                        ),
                        const SizedBox(width: 4),
                        Text(
                          '下载这张',
                          style: textTheme.labelSmall?.copyWith(
                            fontSize: 9.5,
                            color: colors.accent,
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
            ],
          ),
        ),
        MouseRegion(
          cursor: SystemMouseCursors.click,
          onEnter: (_) => setState(() => _hovered = true),
          onExit: (_) => setState(() => _hovered = false),
          child: GestureDetector(
            behavior: HitTestBehavior.opaque,
            onTap: widget.onTap,
            child: AnimatedContainer(
              duration: NexusDurations.fast,
              decoration: BoxDecoration(
                borderRadius: NexusRadii.md,
                border: Border.all(
                  color: _hovered ? colors.accent : colors.hairline,
                ),
              ),
              clipBehavior: Clip.antiAlias,
              child: NexusImage(
                widget.media.imageUrl,
                width: double.infinity,
                fit: BoxFit.fitWidth,
                errorWidget: Container(
                  height: 320,
                  color: colors.panel,
                  alignment: Alignment.center,
                  child: Text(
                    '这张图加载失败，可以复制原页地址后到浏览器查看。',
                    style: textTheme.bodySmall,
                  ),
                ),
                placeholder: Container(
                  height: 420,
                  color: colors.panel,
                  alignment: Alignment.center,
                  child: Text(
                    '正在加载图片…',
                    style: textTheme.bodySmall?.copyWith(color: colors.muted),
                  ),
                ),
              ),
            ),
          ),
        ),
      ],
    );
  }
}

class _VideoPlate extends StatelessWidget {
  const _VideoPlate({
    required this.media,
    required this.directDownload,
    required this.onPlay,
    required this.onCopy,
    required this.onDownload,
  });

  final GalleryMedia media;
  final bool directDownload;
  final VoidCallback onPlay;
  final VoidCallback onCopy;
  final VoidCallback onDownload;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      padding: const EdgeInsets.all(18),
      decoration: BoxDecoration(
        borderRadius: NexusRadii.lg,
        border: Border.all(color: colors.hairline),
        color: colors.panel,
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.center,
        children: <Widget>[
          InkWell(
            onTap: onPlay,
            borderRadius: NexusRadii.md,
            child: Container(
              width: 120,
              height: 76,
              decoration: BoxDecoration(
                color: colors.ink,
                borderRadius: NexusRadii.md,
              ),
              alignment: Alignment.center,
              child: Icon(
                Icons.play_arrow_rounded,
                size: 34,
                color: colors.onAccent,
              ),
            ),
          ),
          const SizedBox(width: 18),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text('视频', style: textTheme.titleMedium),
                const SizedBox(height: 5),
                Text(
                  directDownload
                      ? '这个视频是可下载的文件，也可以直接在应用内播放。'
                      : '内嵌播放器会在应用内打开，由源站控制清晰度和播放控件。',
                  style: textTheme.bodySmall,
                ),
                const SizedBox(height: 7),
                Text(
                  media.url,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.labelSmall?.copyWith(
                    fontSize: 10,
                    letterSpacing: 0.2,
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(width: 16),
          Wrap(
            spacing: 6,
            children: <Widget>[
              TextButton.icon(
                onPressed: onPlay,
                icon: const Icon(Icons.play_circle_outline, size: 17),
                label: const Text('播放'),
              ),
              TextButton(onPressed: onDownload, child: const Text('下载')),
              TextButton(onPressed: onCopy, child: const Text('复制地址')),
            ],
          ),
        ],
      ),
    );
  }
}

class _DownloadProgressDialog extends StatelessWidget {
  const _DownloadProgressDialog({required this.progress});

  final ValueNotifier<({int done, int total})> progress;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return AlertDialog(
      backgroundColor: colors.panel,
      shape: const RoundedRectangleBorder(borderRadius: NexusRadii.lg),
      title: Text('正在下载', style: textTheme.titleMedium),
      content: ValueListenableBuilder<({int done, int total})>(
        valueListenable: progress,
        builder: (context, value, _) {
          final ratio = value.total == 0 ? 0.0 : value.done / value.total;
          return SizedBox(
            width: 360,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                ClipRRect(
                  borderRadius: NexusRadii.pill,
                  child: LinearProgressIndicator(
                    value: ratio,
                    minHeight: 6,
                    backgroundColor: colors.hairline,
                  ),
                ),
                const SizedBox(height: 10),
                Text(
                  '${value.done} / ${value.total}',
                  style: textTheme.bodySmall,
                ),
              ],
            ),
          );
        },
      ),
    );
  }
}

class _DetailTopBar extends StatelessWidget {
  const _DetailTopBar({
    required this.title,
    required this.sourceName,
    required this.favoriteButton,
    required this.onDownload,
    required this.onBack,
  });

  final String title;
  final String sourceName;
  final Widget favoriteButton;
  final VoidCallback? onDownload;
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
            tooltip: '返回图库',
            icon: Icon(Icons.arrow_back, size: 20, color: colors.ink),
            padding: EdgeInsets.zero,
            constraints: const BoxConstraints.tightFor(width: 34, height: 34),
          ),
          const SizedBox(width: 12),
          Text('图库', style: textTheme.labelLarge?.copyWith(fontSize: 12.5)),
          const SizedBox(width: 10),
          Text('/', style: textTheme.labelSmall),
          const SizedBox(width: 10),
          Expanded(
            child: Text(
              title.isEmpty ? '图集' : title,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: textTheme.bodyMedium?.copyWith(fontSize: 13),
            ),
          ),
          if (sourceName.isNotEmpty) ...<Widget>[
            const SizedBox(width: 16),
            Text(
              sourceName,
              style: textTheme.labelSmall?.copyWith(
                fontSize: 9.5,
                color: colors.muted,
              ),
            ),
          ],
          const SizedBox(width: 14),
          favoriteButton,
          const SizedBox(width: 4),
          IconButton(
            onPressed: onDownload,
            tooltip: '下载全部图片',
            icon: Icon(Icons.download_outlined, size: 19, color: colors.muted),
            style: IconButton.styleFrom(
              shape: const RoundedRectangleBorder(borderRadius: NexusRadii.md),
            ),
          ),
        ],
      ),
    );
  }
}
