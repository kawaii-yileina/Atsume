import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../model/discover_models.dart';

/// 影视分类：全部 / 电影 / 连续剧。
class DiscoverDramaCategoryTabs extends StatelessWidget {
  const DiscoverDramaCategoryTabs({
    super.key,
    required this.category,
    required this.counts,
    required this.onSelect,
  });

  final DramaCategory category;
  final Map<DramaCategory, int> counts;
  final ValueChanged<DramaCategory> onSelect;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Row(
      children: <Widget>[
        for (final item in DramaCategory.values) ...<Widget>[
          if (item != DramaCategory.values.first) const SizedBox(width: 6),
          InkWell(
            key: ValueKey<String>('drama-category-${item.name}'),
            onTap: () => onSelect(item),
            borderRadius: AtsumeRadii.md,
            child: Container(
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 7),
              decoration: BoxDecoration(
                color: item == category
                    ? colors.accent.withValues(alpha: 0.10)
                    : Colors.transparent,
                borderRadius: AtsumeRadii.md,
              ),
              child: Text.rich(
                TextSpan(
                  children: <InlineSpan>[
                    TextSpan(text: item.label),
                    TextSpan(
                      text: ' ${counts[item] ?? 0}',
                      style: TextStyle(
                        fontSize: 11,
                        color: item == category
                            ? colors.accent.withValues(alpha: 0.78)
                            : colors.muted.withValues(alpha: 0.85),
                      ),
                    ),
                  ],
                ),
                style: textTheme.labelMedium?.copyWith(
                  fontSize: 12.5,
                  color: item == category ? colors.accent : colors.muted,
                  fontWeight: item == category
                      ? FontWeight.w600
                      : FontWeight.w400,
                ),
              ),
            ),
          ),
        ],
      ],
    );
  }
}
