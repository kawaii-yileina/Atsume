import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../../favorites/model/favorite_status.dart';
import '../../favorites/widgets/favorite_menu_button.dart';
import '../../shared/atsume_cover.dart';
import '../model/mine_models.dart';

class MineFavoriteTile extends StatefulWidget {
  const MineFavoriteTile({
    super.key,
    required this.entry,
    required this.onTap,
    required this.onFavoriteChanged,
  });

  final FavoriteEntry entry;
  final VoidCallback onTap;
  final ValueChanged<FavoriteStatus?> onFavoriteChanged;

  @override
  State<MineFavoriteTile> createState() => _FavoriteTileState();
}

class _FavoriteTileState extends State<MineFavoriteTile> {
  bool _hovered = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final entry = widget.entry;
    final meta = <String>[
      entry.typeLabel,
      if (entry.source.isNotEmpty) entry.source,
    ];
    final coverFallback = Container(
      color: colors.panel,
      alignment: Alignment.center,
      child: Text(entry.typeLabel, style: textTheme.labelSmall),
    );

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
                    AtsumeCover(
                      url: entry.coverUrl,
                      placeholder: coverFallback,
                      emptyWidget: coverFallback,
                      errorWidget: coverFallback,
                    ),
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
