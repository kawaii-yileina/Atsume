import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import '../../../core/image/atsume_image.dart';
import '../../../design/tokens.dart';
import '../model/gallery_models.dart';

/// 打开整组图片的沉浸式浏览层。
Future<void> showGalleryViewer(
  BuildContext context, {
  required List<GalleryMedia> images,
  required String title,
  int initialIndex = 0,
}) {
  if (images.isEmpty) {
    return Future<void>.value();
  }
  return showDialog<void>(
    context: context,
    barrierColor: Colors.black,
    builder: (context) => GalleryViewerDialog(
      images: images,
      title: title,
      initialIndex: initialIndex,
    ),
  );
}

/// 全屏看图：左右切换，Esc 关闭，图片可缩放。
class GalleryViewerDialog extends StatefulWidget {
  const GalleryViewerDialog({
    super.key,
    required this.images,
    required this.title,
    this.initialIndex = 0,
  });

  final List<GalleryMedia> images;
  final String title;
  final int initialIndex;

  @override
  State<GalleryViewerDialog> createState() => _GalleryViewerDialogState();
}

class _GalleryViewerDialogState extends State<GalleryViewerDialog> {
  late int _index;

  @override
  void initState() {
    super.initState();
    _index = widget.initialIndex.clamp(0, widget.images.length - 1);
  }

  void _move(int delta) {
    final next = _index + delta;
    if (next < 0 || next >= widget.images.length) {
      return;
    }
    setState(() => _index = next);
  }

  @override
  Widget build(BuildContext context) {
    final textTheme = Theme.of(context).textTheme;
    final media = widget.images[_index];

    return Dialog(
      backgroundColor: Colors.black,
      insetPadding: EdgeInsets.zero,
      shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
      child: CallbackShortcuts(
        bindings: <ShortcutActivator, VoidCallback>{
          const SingleActivator(LogicalKeyboardKey.arrowLeft): () => _move(-1),
          const SingleActivator(LogicalKeyboardKey.arrowRight): () => _move(1),
          const SingleActivator(LogicalKeyboardKey.escape): () =>
              Navigator.of(context).pop(),
        },
        child: Focus(
          autofocus: true,
          child: Stack(
            fit: StackFit.expand,
            children: <Widget>[
              InteractiveViewer(
                key: ValueKey<String>('viewer-${media.url}-$_index'),
                minScale: 1,
                maxScale: 4,
                child: Center(
                  child: AtsumeImage(
                    media.imageUrl,
                    fit: BoxFit.contain,
                    errorWidget: Text(
                      '这张图加载失败，可以关闭后打开源站查看。',
                      style: textTheme.bodySmall?.copyWith(
                        color: Colors.white70,
                      ),
                    ),
                    placeholder: Text(
                      '正在加载图片…',
                      style: textTheme.bodySmall?.copyWith(
                        color: Colors.white70,
                      ),
                    ),
                  ),
                ),
              ),
              Positioned(
                left: 0,
                right: 0,
                top: 0,
                child: Container(
                  padding: const EdgeInsets.fromLTRB(24, 16, 16, 16),
                  color: Colors.black.withValues(alpha: 0.55),
                  child: Row(
                    children: <Widget>[
                      Expanded(
                        child: Text(
                          widget.title,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: textTheme.bodyMedium?.copyWith(
                            fontSize: 13,
                            color: Colors.white,
                          ),
                        ),
                      ),
                      const SizedBox(width: 20),
                      Text(
                        '${_index + 1} / ${widget.images.length}',
                        style: textTheme.labelSmall?.copyWith(
                          color: Colors.white70,
                          fontSize: 10.5,
                        ),
                      ),
                      const SizedBox(width: 16),
                      IconButton(
                        onPressed: () => Navigator.of(context).pop(),
                        tooltip: '关闭（Esc）',
                        icon: const Icon(Icons.close, size: 20),
                        color: Colors.white,
                      ),
                    ],
                  ),
                ),
              ),
              if (_index > 0)
                Positioned(
                  left: 16,
                  top: 0,
                  bottom: 0,
                  child: Center(
                    child: _ViewerArrow(
                      icon: Icons.chevron_left,
                      tooltip: '上一张（←）',
                      onPressed: () => _move(-1),
                    ),
                  ),
                ),
              if (_index < widget.images.length - 1)
                Positioned(
                  right: 16,
                  top: 0,
                  bottom: 0,
                  child: Center(
                    child: _ViewerArrow(
                      icon: Icons.chevron_right,
                      tooltip: '下一张（→）',
                      onPressed: () => _move(1),
                    ),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

class _ViewerArrow extends StatelessWidget {
  const _ViewerArrow({
    required this.icon,
    required this.tooltip,
    required this.onPressed,
  });

  final IconData icon;
  final String tooltip;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    return IconButton(
      onPressed: onPressed,
      tooltip: tooltip,
      icon: Icon(icon, size: 30),
      color: Colors.white70,
      style: IconButton.styleFrom(
        backgroundColor: Colors.black.withValues(alpha: 0.45),
        shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
        padding: const EdgeInsets.all(10),
      ),
    );
  }
}
