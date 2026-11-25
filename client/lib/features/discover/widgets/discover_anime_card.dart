import 'package:material_ui/material_ui.dart';

import '../../../core/image/nexus_image.dart';
import '../../../design/tokens.dart';
import '../model/discover_models.dart';

/// 发现页的一张番剧卡片。
///
/// 只保留封面、两行标题和一行元信息；日历接口没有集数和标签，
/// 这里不补假字段，元信息固定为「评分 · 在追人数」。
///
/// 悬停时同时改变底色、描边和封面缩放，让指针落在哪一张上一眼可见；
/// 变化幅度刻意压得很小，不做弹跳或大幅位移。
class DiscoverAnimeCard extends StatefulWidget {
  const DiscoverAnimeCard({
    super.key,
    required this.anime,
    required this.onTap,
    this.watching = false,
    this.showYear = false,
  });

  final DiscoverAnime anime;
  final VoidCallback onTap;
  final bool watching;

  /// 往季列表在元信息前加年份，当季传 false 避免重复。
  final bool showYear;

  @override
  State<DiscoverAnimeCard> createState() => _DiscoverAnimeCardState();
}

class _DiscoverAnimeCardState extends State<DiscoverAnimeCard> {
  bool _hovered = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final anime = widget.anime;
    final metaLine = widget.showYear
        ? '${anime.year > 0 ? '${anime.year} · ' : ''}${anime.metaLine}'
        : anime.metaLine;
    // 往季卡片右下角展示评分人数，解释为什么排序靠前；当季仍展示在追人数
    final sideLine = widget.showYear ? anime.ratedLine : anime.doingLine;

    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => _setHovered(true),
      onExit: (_) => _setHovered(false),
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 140),
        curve: Curves.easeOut,
        decoration: BoxDecoration(
          color: _hovered
              ? colors.accent.withValues(alpha: 0.06)
              : Colors.transparent,
          borderRadius: NexusRadii.md,
          border: Border.all(
            color: _hovered
                ? colors.accent.withValues(alpha: 0.32)
                : Colors.transparent,
          ),
        ),
        child: InkWell(
          onTap: widget.onTap,
          borderRadius: NexusRadii.md,
          hoverColor: Colors.transparent,
          child: Padding(
            padding: const EdgeInsets.all(4),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                AnimatedScale(
                  scale: _hovered ? 1.012 : 1,
                  duration: const Duration(milliseconds: 140),
                  curve: Curves.easeOut,
                  child: AspectRatio(
                    aspectRatio: 2 / 3,
                    child: ClipRRect(
                      borderRadius: NexusRadii.md,
                      child: DecoratedBox(
                        decoration: BoxDecoration(
                          border: Border.all(
                            color: _hovered
                                ? colors.accent.withValues(alpha: 0.45)
                                : colors.hairline,
                          ),
                          borderRadius: NexusRadii.md,
                        ),
                        child: Stack(
                          fit: StackFit.expand,
                          children: <Widget>[
                            _Cover(url: anime.coverUrl),
                            if (widget.watching)
                              Positioned(
                                top: 8,
                                right: 8,
                                child: Tooltip(
                                  message: '收藏为「在看」',
                                  child: Container(
                                    padding: const EdgeInsets.all(5),
                                    decoration: BoxDecoration(
                                      color: colors.accent,
                                      borderRadius: NexusRadii.sm,
                                    ),
                                    child: Icon(
                                      Icons.bookmark_rounded,
                                      size: 14,
                                      color: colors.onAccent,
                                    ),
                                  ),
                                ),
                              ),
                          ],
                        ),
                      ),
                    ),
                  ),
                ),
                const SizedBox(height: 10),
                SizedBox(
                  height: 42,
                  child: Align(
                    alignment: Alignment.topLeft,
                    child: Text(
                      anime.title.isEmpty ? '未命名作品' : anime.title,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.titleMedium?.copyWith(
                        fontSize: 14.5,
                        height: 1.35,
                        fontWeight: FontWeight.w500,
                        color: _hovered ? colors.accent : colors.ink,
                      ),
                    ),
                  ),
                ),
                const SizedBox(height: 3),
                Text(
                  metaLine,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.labelSmall?.copyWith(fontSize: 11),
                ),
                const SizedBox(height: 4),
                // 标签行始终占位，避免没有标签的卡片把下一行标题顶上去；
                // 在追人数放右侧，和左边标签分开，窄卡片上也读得清
                SizedBox(
                  height: 16,
                  child: Row(
                    children: <Widget>[
                      Expanded(
                        child: Align(
                          alignment: Alignment.centerLeft,
                          child: Text(
                            anime.cardTags.join(' · '),
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: textTheme.labelSmall?.copyWith(
                              fontSize: 11,
                              color: colors.muted,
                            ),
                          ),
                        ),
                      ),
                      if (sideLine.isNotEmpty) ...<Widget>[
                        const SizedBox(width: 8),
                        Text(
                          sideLine,
                          maxLines: 1,
                          style: textTheme.labelSmall?.copyWith(
                            fontSize: 11,
                            color: colors.muted,
                          ),
                        ),
                      ],
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  void _setHovered(bool value) {
    if (_hovered == value) {
      return;
    }
    setState(() => _hovered = value);
  }
}

class _Cover extends StatelessWidget {
  const _Cover({required this.url});

  final String url;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    if (url.isEmpty) {
      return _placeholder(colors);
    }
    return NexusImage(
      url,
      placeholder: ColoredBox(color: colors.panel),
      errorWidget: _placeholder(colors),
    );
  }

  Widget _placeholder(NexusColors colors) {
    return ColoredBox(
      color: colors.panel,
      child: Center(
        child: Icon(
          Icons.image_not_supported_outlined,
          size: 20,
          color: colors.muted,
        ),
      ),
    );
  }
}
