import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../model/discover_models.dart';

/// 七天放送切换。
///
/// 默认停在今天；每个胶囊带当天数量，用户不用逐个点开才知道哪天有新番。
class DiscoverWeekStrip extends StatelessWidget {
  const DiscoverWeekStrip({
    super.key,
    required this.days,
    required this.selected,
    required this.today,
    required this.onSelect,
  });

  final List<DiscoverDay> days;
  final int selected;
  final int today;
  final ValueChanged<int> onSelect;

  static const List<String> _labels = <String>[
    '周一',
    '周二',
    '周三',
    '周四',
    '周五',
    '周六',
    '周日',
  ];

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;

    return Container(
      padding: const EdgeInsets.all(4),
      decoration: BoxDecoration(
        color: colors.panel,
        borderRadius: AtsumeRadii.lg,
        border: Border.all(color: colors.hairline),
      ),
      child: Row(
        children: <Widget>[
          for (int weekday = 1; weekday <= 7; weekday++)
            Expanded(
              child: _DayTab(
                label: weekday == today ? '今天' : _labels[weekday - 1],
                count: _countOf(weekday),
                selected: weekday == selected,
                isToday: weekday == today,
                onTap: () => onSelect(weekday),
              ),
            ),
        ],
      ),
    );
  }

  int _countOf(int weekday) {
    for (final day in days) {
      if (day.weekday == weekday) {
        return day.items.length;
      }
    }
    return 0;
  }
}

class _DayTab extends StatelessWidget {
  const _DayTab({
    required this.label,
    required this.count,
    required this.selected,
    required this.isToday,
    required this.onTap,
  });

  final String label;
  final int count;
  final bool selected;
  final bool isToday;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return InkWell(
      onTap: onTap,
      borderRadius: AtsumeRadii.md,
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 140),
        curve: Curves.easeOut,
        padding: const EdgeInsets.symmetric(vertical: 7),
        decoration: BoxDecoration(
          color: selected ? colors.accent : Colors.transparent,
          borderRadius: AtsumeRadii.md,
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            Text(
              label,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: textTheme.labelMedium?.copyWith(
                fontSize: 12,
                color: selected ? colors.onAccent : colors.ink,
                fontWeight: selected || isToday
                    ? FontWeight.w600
                    : FontWeight.w400,
              ),
            ),
            const SizedBox(height: 2),
            Text(
              '$count',
              style: textTheme.labelSmall?.copyWith(
                fontSize: 10.5,
                color: selected
                    ? colors.onAccent.withValues(alpha: 0.78)
                    : colors.muted,
              ),
            ),
          ],
        ),
      ),
    );
  }
}
