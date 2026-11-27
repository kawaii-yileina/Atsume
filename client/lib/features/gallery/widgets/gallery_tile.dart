import 'package:material_ui/material_ui.dart';

import '../../../core/image/atsume_image.dart';
import '../../../design/tokens.dart';
import '../../favorites/widgets/favorite_menu_button.dart';
import '../model/gallery_models.dart';

/// 图库网格里的一张图。
///
/// 图片是唯一主角：不套圆角卡片、不加阴影；编号、标题和来源用细线与等宽字
/// 延续索引页的目录气质。
class GalleryTile extends StatefulWidget {
  const GalleryTile({
    super.key,
    required this.number,
    required this.entry,
    required this.onTap,
    this.favorited = false,
    this.onFavoriteChanged,
  });

  final int number;
  final GalleryEntry entry;
  final VoidCallback onTap;
  final bool favorited;
  final ValueChanged<bool>? onFavoriteChanged;

  @override
  State<GalleryTile> createState() => _GalleryTileState();
}

class _GalleryTileState extends State<GalleryTile> {
  bool _hovered = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final entry = widget.entry;

    final meta = <String>[
      if (entry.sourceName.isNotEmpty) entry.sourceName,
      if (entry.author.isNotEmpty) entry.author,
      if (entry.isGallery) '图集' else '单图',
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
              duration: AtsumeDurations.base,
              curve: Curves.easeOut,
              decoration: BoxDecoration(
                borderRadius: AtsumeRadii.md,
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
                    _Preview(entry: entry),
                    Positioned(
                      left: 0,
                      top: 0,
                      child: Container(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 7,
                          vertical: 4,
                        ),
                        decoration: BoxDecoration(
                          color: colors.panel.withValues(alpha: 0.92),
                          borderRadius: const BorderRadius.only(
                            bottomRight: Radius.circular(10),
                          ),
                        ),
                        child: Text(
                          widget.number.toString().padLeft(2, '0'),
                          style: textTheme.labelSmall?.copyWith(
                            fontSize: 9.5,
                            letterSpacing: 1,
                            color: _hovered ? colors.accent : colors.muted,
                          ),
                        ),
                      ),
                    ),
                    if (widget.onFavoriteChanged != null)
                      Positioned(
                        right: 8,
                        top: 8,
                        child: FavoriteMenuButton(
                          contentType: entry.favoriteContentType,
                          contentKey: entry.favoriteContentKey,
                          source: entry.sourceName,
                          title: entry.title,
                          coverUrl: entry.previewUrl,
                          detailUrl: entry.targetUrl,
                          tags: entry.tags,
                          favorited: widget.favorited,
                          compact: true,
                          onChanged: (status) =>
                              widget.onFavoriteChanged?.call(status != null),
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
            if (meta.isNotEmpty) ...<Widget>[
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
          ],
        ),
      ),
    );
  }
}

class _Preview extends StatelessWidget {
  const _Preview({required this.entry});

  final GalleryEntry entry;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final fallback = Container(
      color: colors.panel,
      alignment: Alignment.center,
      child: Text(
        entry.isGallery ? '图集' : '图片',
        style: textTheme.labelSmall?.copyWith(color: colors.muted),
      ),
    );

    final url = entry.previewUrl;
    if (url.isEmpty) {
      return fallback;
    }
    return AtsumeImage(url, placeholder: fallback, errorWidget: fallback);
  }
}
