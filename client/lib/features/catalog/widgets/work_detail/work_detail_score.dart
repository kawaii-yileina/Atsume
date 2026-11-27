import 'package:material_ui/material_ui.dart';

import '../../../../design/tokens.dart';
import '../../model/work_models.dart';
import 'work_detail_formatters.dart';

/// Bangumi 总分、排名和评分人数。
class WorkDetailScoreBlock extends StatelessWidget {
  const WorkDetailScoreBlock({super.key, required this.meta});

  final AnimeMeta meta;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    if (meta.score <= 0) {
      return Text('Bangumi 暂无评分', style: textTheme.bodySmall);
    }

    return Row(
      crossAxisAlignment: CrossAxisAlignment.end,
      children: <Widget>[
        Text(
          meta.score.toStringAsFixed(1),
          style: textTheme.displaySmall?.copyWith(
            fontSize: 40,
            height: 1,
            color: colors.ink,
          ),
        ),
        const SizedBox(width: 12),
        Padding(
          padding: const EdgeInsets.only(bottom: 3),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text('Bangumi 评分', style: textTheme.labelSmall),
              const SizedBox(height: 3),
              Text(
                <String>[
                  if (meta.rank > 0) '排名 #${meta.rank}',
                  if (meta.votes > 0) '${formatCompactCount(meta.votes)}人评分',
                ].join(' · '),
                style: textTheme.labelMedium?.copyWith(
                  fontSize: 11,
                  color: colors.muted,
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }
}

/// 10 档评分分布。悬停或键盘聚焦某根柱子时显示人数和占比。
class WorkDetailRatingChart extends StatefulWidget {
  const WorkDetailRatingChart({super.key, required this.counts});

  final List<int> counts;

  @override
  State<WorkDetailRatingChart> createState() => _RatingChartState();
}

class _RatingChartState extends State<WorkDetailRatingChart> {
  int? _hovered;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final counts = widget.counts.length == 10
        ? widget.counts
        : const <int>[0, 0, 0, 0, 0, 0, 0, 0, 0, 0];
    final total = counts.fold<int>(0, (sum, value) => sum + value);

    if (total <= 0) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text('评分透视', style: textTheme.labelSmall),
          const SizedBox(height: 12),
          Text(
            '还没有足够的评分数据。',
            style: textTheme.bodySmall?.copyWith(
              fontSize: 12,
              color: colors.muted,
            ),
          ),
        ],
      );
    }

    final maxCount = counts.reduce(
      (left, right) => left > right ? left : right,
    );
    final active = _hovered;
    final activeCount = active == null ? 0 : counts[active];
    final activePercent = activeCount * 100 / total;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Text('评分透视', style: textTheme.labelSmall),
            const Spacer(),
            Text(
              active == null
                  ? ''
                  : '${active + 1} 分 · ${formatCompactCount(activeCount)}人 · '
                        '${activePercent.toStringAsFixed(1)}%',
              style: textTheme.bodySmall?.copyWith(
                fontSize: 11.5,
                color: active == null ? Colors.transparent : colors.ink,
              ),
            ),
          ],
        ),
        const SizedBox(height: 14),
        Row(
          crossAxisAlignment: CrossAxisAlignment.end,
          children: <Widget>[
            for (var index = 0; index < 10; index++)
              Expanded(
                child: _RatingBar(
                  key: ValueKey<String>('rating-bar-${index + 1}'),
                  score: index + 1,
                  count: counts[index],
                  height: 10 + counts[index] / maxCount * 86,
                  selected: active == index,
                  onHover: (hovered) {
                    if (hovered && _hovered != index) {
                      setState(() => _hovered = index);
                    } else if (!hovered && _hovered == index) {
                      setState(() => _hovered = null);
                    }
                  },
                ),
              ),
          ],
        ),
        const SizedBox(height: 6),
        Row(
          children: <Widget>[
            for (var index = 0; index < 10; index++)
              Expanded(
                child: Text(
                  '${index + 1}',
                  textAlign: TextAlign.center,
                  style: textTheme.labelSmall?.copyWith(
                    fontSize: 10,
                    color: active == index ? colors.ink : colors.muted,
                  ),
                ),
              ),
          ],
        ),
      ],
    );
  }
}

class _RatingBar extends StatelessWidget {
  const _RatingBar({
    super.key,
    required this.score,
    required this.count,
    required this.height,
    required this.selected,
    required this.onHover,
  });

  final int score;
  final int count;
  final double height;
  final bool selected;
  final ValueChanged<bool> onHover;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;

    return Semantics(
      label: '$score 分，$count 人评分',
      child: Focus(
        onFocusChange: onHover,
        child: MouseRegion(
          cursor: SystemMouseCursors.basic,
          onEnter: (_) => onHover(true),
          onExit: (_) => onHover(false),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 3),
            child: Align(
              alignment: Alignment.bottomCenter,
              child: AnimatedContainer(
                duration: AtsumeDurations.fast,
                curve: Curves.easeOut,
                height: height,
                decoration: BoxDecoration(
                  color: selected
                      ? colors.accent
                      : colors.accent.withValues(alpha: 0.42),
                  borderRadius: const BorderRadius.vertical(
                    top: Radius.circular(3),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}
