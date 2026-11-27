import 'package:material_ui/material_ui.dart';

import '../../../../design/tokens.dart';
import '../../model/work_models.dart';
import 'work_detail_formatters.dart';
import 'work_detail_text.dart';

/// 概览：简介全文与 Bangumi 全部标签。
class WorkDetailOverviewTab extends StatelessWidget {
  const WorkDetailOverviewTab({
    super.key,
    required this.detail,
    required this.item,
    required this.onTagSelected,
  });

  final WorkDetail detail;
  final WorkItem item;
  final ValueChanged<String> onTagSelected;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final summary = detail.summary;
    final meta = detail.animeMeta;
    final description = meta != null && meta.summary.isNotEmpty
        ? meta.summary
        : (summary.description.isNotEmpty
              ? summary.description
              : item.description);
    final tags = meta?.tagStats ?? const <AnimeTagStat>[];

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        if (description.isNotEmpty) ...<Widget>[
          Text('简介', style: textTheme.labelSmall),
          const SizedBox(height: 12),
          WorkDetailExpandableText(
            text: description,
            style: textTheme.bodyMedium?.copyWith(fontSize: 14, height: 1.75),
            maxLines: 8,
          ),
        ] else ...<Widget>[
          Text(
            '这部作品没有提供简介。',
            style: textTheme.bodySmall?.copyWith(color: colors.muted),
          ),
        ],
        if (tags.isNotEmpty) ...<Widget>[
          const SizedBox(height: 36),
          Text('标签', style: textTheme.labelSmall),
          const SizedBox(height: 14),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: <Widget>[
              for (final tag in tags)
                WorkDetailTagPill(
                  key: ValueKey<String>('detail-tag-${tag.name}'),
                  tag: tag,
                  onTap: () => onTagSelected(tag.name),
                ),
            ],
          ),
        ],
        if (meta == null) ...<Widget>[
          const SizedBox(height: 28),
          Text(
            '未匹配到 Bangumi 条目，以上信息来自数据源。',
            style: textTheme.bodySmall?.copyWith(color: colors.muted),
          ),
        ],
      ],
    );
  }
}

/// 可点击标签：点击后用标签名搜索番剧；悬停时底色、描边和文字平滑过渡。
class WorkDetailTagPill extends StatefulWidget {
  const WorkDetailTagPill({super.key, required this.tag, required this.onTap});

  final AnimeTagStat tag;
  final VoidCallback onTap;

  @override
  State<WorkDetailTagPill> createState() => _TagPillState();
}

class _TagPillState extends State<WorkDetailTagPill> {
  bool _highlighted = false;

  void _setHighlighted(bool value) {
    if (_highlighted == value) {
      return;
    }
    setState(() => _highlighted = value);
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final tag = widget.tag;
    // 系统开启“减少动效”时直接切换颜色，不做过渡。
    final duration = MediaQuery.disableAnimationsOf(context)
        ? Duration.zero
        : const Duration(milliseconds: 140);

    return Semantics(
      button: true,
      label: tag.count > 0
          ? '${tag.name}，${formatCompactCount(tag.count)}人'
          : tag.name,
      child: InkWell(
        onTap: widget.onTap,
        onHover: _setHighlighted,
        onFocusChange: _setHighlighted,
        borderRadius: AtsumeRadii.sm,
        child: AnimatedContainer(
          duration: duration,
          curve: Curves.easeOut,
          padding: const EdgeInsets.symmetric(horizontal: 11, vertical: 6),
          decoration: BoxDecoration(
            color: _highlighted
                ? colors.accent.withValues(alpha: 0.08)
                : Colors.transparent,
            borderRadius: AtsumeRadii.sm,
            border: Border.all(
              color: _highlighted
                  ? colors.accent.withValues(alpha: 0.55)
                  : colors.hairline,
            ),
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              AnimatedDefaultTextStyle(
                duration: duration,
                curve: Curves.easeOut,
                style:
                    textTheme.bodySmall?.copyWith(
                      fontSize: 12.5,
                      color: _highlighted ? colors.accent : colors.ink,
                    ) ??
                    const TextStyle(fontSize: 12.5),
                child: Text(tag.name),
              ),
              if (tag.count > 0) ...<Widget>[
                const SizedBox(width: 7),
                AnimatedDefaultTextStyle(
                  duration: duration,
                  curve: Curves.easeOut,
                  style:
                      textTheme.labelSmall?.copyWith(
                        fontSize: 10,
                        color: _highlighted
                            ? colors.accent.withValues(alpha: 0.8)
                            : colors.muted,
                      ) ??
                      const TextStyle(fontSize: 10),
                  child: Text(formatCompactCount(tag.count)),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}
