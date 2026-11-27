import 'package:material_ui/material_ui.dart';

import '../../../../core/image/atsume_image.dart';
import '../../../../design/tokens.dart';
import '../../model/gallery_models.dart';

/// 图集里的一张图：序号、悬停下下载、点击进入大图浏览。
class GalleryImagePlate extends StatefulWidget {
  const GalleryImagePlate({
    super.key,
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
  State<GalleryImagePlate> createState() => _ImagePlateState();
}

class _ImagePlateState extends State<GalleryImagePlate> {
  bool _hovered = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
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
                  borderRadius: AtsumeRadii.sm,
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
              duration: AtsumeDurations.fast,
              decoration: BoxDecoration(
                borderRadius: AtsumeRadii.md,
                border: Border.all(
                  color: _hovered ? colors.accent : colors.hairline,
                ),
              ),
              clipBehavior: Clip.antiAlias,
              child: AtsumeImage(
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
