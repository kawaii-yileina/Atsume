import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../model/discover_filter.dart';

/// 发现页的筛选面板：题材、来源、地区三组，往季番剧再多一组年份。
///
/// 每个标签后面显示当前候选里的作品数，用户点之前就能知道有没有结果。
/// 数字只统计当前页签的候选（当天放送或本季热门），不随已选条件变化，
/// 否则选中一个条件后其它数字全变成 0，反而看不出还能选什么。
///
/// 年份没有数量：往季年份是按需抓取，预抓所有年份只为了显示数字会拖慢首次打开。
class DiscoverFilterPanel extends StatelessWidget {
  const DiscoverFilterPanel({
    super.key,
    required this.filter,
    required this.counts,
    required this.yearOptions,
    required this.selectedYears,
    required this.onToggle,
    required this.onToggleYear,
    required this.onClear,
    required this.canClear,
    required this.onClose,
  });

  final DiscoverFilter filter;
  final Map<DiscoverTagGroup, Map<String, int>> counts;

  /// 往季页签可选的年份；为空时不显示年份组。
  final List<int> yearOptions;

  final Set<int> selectedYears;
  final void Function(DiscoverTagGroup group, String tag) onToggle;
  final ValueChanged<int> onToggleYear;
  final VoidCallback onClear;
  final bool canClear;
  final VoidCallback onClose;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return ConstrainedBox(
      constraints: const BoxConstraints(
        minWidth: 322,
        maxWidth: 360,
        maxHeight: 470,
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 14, 16, 0),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text('筛选', style: textTheme.titleSmall?.copyWith(fontSize: 13)),
                const SizedBox(height: 4),
                Text(
                  '同一组里可多选，符合任意一个就会显示；不同组之间要同时满足。',
                  style: textTheme.labelSmall?.copyWith(
                    fontSize: 11,
                    height: 1.4,
                    color: colors.muted,
                  ),
                ),
              ],
            ),
          ),
          Flexible(
            child: SingleChildScrollView(
              // 面板在浮层里，不能和页面的滚动视图共用 PrimaryScrollController
              primary: false,
              padding: const EdgeInsets.fromLTRB(16, 10, 16, 6),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  for (final group in DiscoverTagGroup.values)
                    ..._buildGroup(context, group, colors, textTheme),
                  ..._buildYearGroup(colors, textTheme),
                ],
              ),
            ),
          ),
          Container(height: 1, color: colors.hairline),
          Padding(
            padding: const EdgeInsets.fromLTRB(10, 6, 10, 6),
            child: Row(
              children: <Widget>[
                TextButton(
                  onPressed: canClear ? onClear : null,
                  style: TextButton.styleFrom(
                    foregroundColor: colors.muted,
                    minimumSize: Size.zero,
                    padding: const EdgeInsets.symmetric(
                      horizontal: 8,
                      vertical: 6,
                    ),
                    tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                  ),
                  child: const Text('清除全部'),
                ),
                const Spacer(),
                TextButton(
                  onPressed: onClose,
                  style: TextButton.styleFrom(
                    foregroundColor: colors.accent,
                    minimumSize: Size.zero,
                    padding: const EdgeInsets.symmetric(
                      horizontal: 8,
                      vertical: 6,
                    ),
                    tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                  ),
                  child: const Text('完成'),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  /// 年份组：往季页签专用，不显示作品数。
  List<Widget> _buildYearGroup(AtsumeColors colors, TextTheme textTheme) {
    if (yearOptions.isEmpty) {
      return const <Widget>[];
    }
    final years = <int>[...yearOptions]
      ..sort((left, right) => right.compareTo(left));
    return <Widget>[
      Padding(
        padding: const EdgeInsets.only(top: 6, bottom: 8),
        child: Text(
          '年份',
          style: textTheme.labelSmall?.copyWith(
            fontSize: 11.5,
            color: colors.muted,
          ),
        ),
      ),
      Wrap(
        spacing: 8,
        runSpacing: 8,
        children: <Widget>[
          for (final year in years)
            _TagChip(
              key: ValueKey<String>('filter-year-$year'),
              label: '$year',
              selected: selectedYears.contains(year),
              onTap: () => onToggleYear(year),
            ),
        ],
      ),
      const SizedBox(height: 12),
    ];
  }

  List<Widget> _buildGroup(
    BuildContext context,
    DiscoverTagGroup group,
    AtsumeColors colors,
    TextTheme textTheme,
  ) {
    final entries =
        (counts[group] ?? const <String, int>{}).entries
            .where((entry) => entry.value > 0)
            .toList()
          ..sort((left, right) {
            final byCount = right.value.compareTo(left.value);
            return byCount != 0 ? byCount : left.key.compareTo(right.key);
          });
    if (entries.isEmpty) {
      return const <Widget>[];
    }
    return <Widget>[
      Padding(
        padding: const EdgeInsets.only(top: 6, bottom: 8),
        child: Text(
          group.label,
          style: textTheme.labelSmall?.copyWith(
            fontSize: 11.5,
            color: colors.muted,
          ),
        ),
      ),
      Wrap(
        spacing: 8,
        runSpacing: 8,
        children: <Widget>[
          for (final entry in entries)
            _TagChip(
              key: ValueKey<String>('filter-${group.name}-${entry.key}'),
              label: entry.key,
              count: entry.value,
              selected: filter.contains(group, entry.key),
              onTap: () => onToggle(group, entry.key),
            ),
        ],
      ),
      const SizedBox(height: 12),
    ];
  }
}

class _TagChip extends StatelessWidget {
  const _TagChip({
    super.key,
    required this.label,
    this.count,
    required this.selected,
    required this.onTap,
  });

  final String label;

  /// 空表示这一组不统计数量，例如年份。
  final int? count;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final count = this.count;

    return Semantics(
      button: true,
      selected: selected,
      label: count == null ? label : '$label，$count 部',
      child: InkWell(
        onTap: onTap,
        borderRadius: AtsumeRadii.sm,
        child: AnimatedContainer(
          duration: const Duration(milliseconds: 120),
          curve: Curves.easeOut,
          padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
          decoration: BoxDecoration(
            color: selected
                ? colors.accent.withValues(alpha: 0.10)
                : Colors.transparent,
            borderRadius: AtsumeRadii.sm,
            border: Border.all(
              color: selected
                  ? colors.accent.withValues(alpha: 0.34)
                  : colors.hairline,
            ),
          ),
          child: Text.rich(
            TextSpan(
              children: <InlineSpan>[
                TextSpan(text: label),
                if (count != null)
                  TextSpan(
                    text: ' $count',
                    style: TextStyle(
                      fontSize: 10.5,
                      color: selected
                          ? colors.accent.withValues(alpha: 0.8)
                          : colors.muted,
                    ),
                  ),
              ],
            ),
            style: textTheme.labelMedium?.copyWith(
              fontSize: 12,
              color: selected ? colors.accent : colors.ink,
            ),
          ),
        ),
      ),
    );
  }
}
