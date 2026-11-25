import 'package:material_ui/material_ui.dart';

import '../../../core/image/nexus_image.dart';
import '../../../design/tokens.dart';
import '../model/discover_models.dart';

/// 发现页的一张影视卡片。
///
/// 资源站不给评分，也不保证有清晰的总集数；因此只展示它真实提供的内容：
/// 类型、更新进度、年份地区和更新时间。元信息和悬停反馈与番剧卡片保持一致，
/// 让两个内容类型在切换时不用重新学习操作习惯。
class DiscoverDramaCard extends StatefulWidget {
  const DiscoverDramaCard({
    super.key,
    required this.drama,
    required this.onTap,
  });

  final DiscoverDrama drama;
  final VoidCallback onTap;

  @override
  State<DiscoverDramaCard> createState() => _DiscoverDramaCardState();
}

class _DiscoverDramaCardState extends State<DiscoverDramaCard> {
  bool _hovered = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final drama = widget.drama;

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
                        child: _Cover(url: drama.coverUrl),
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
                      drama.title.isEmpty ? '未命名作品' : drama.title,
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
                  drama.metaLine,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.labelSmall?.copyWith(fontSize: 11),
                ),
                const SizedBox(height: 4),
                SizedBox(
                  height: 16,
                  child: Row(
                    children: <Widget>[
                      Expanded(
                        child: Text(
                          drama.regionLine,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: textTheme.labelSmall?.copyWith(
                            fontSize: 11,
                            color: colors.muted,
                          ),
                        ),
                      ),
                      if (drama.updatedText.isNotEmpty) ...<Widget>[
                        const SizedBox(width: 8),
                        Text(
                          drama.updatedText,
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
