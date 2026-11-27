import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../model/discover_models.dart';

/// 番剧页签：今日放送 / 本季热门 / 往季番剧。
class DiscoverSectionTabs extends StatelessWidget {
  const DiscoverSectionTabs({
    super.key,
    required this.section,
    required this.onSelect,
  });

  final DiscoverFeedSection section;
  final ValueChanged<DiscoverFeedSection> onSelect;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Row(
      children: <Widget>[
        for (final item in DiscoverFeedSection.values) ...<Widget>[
          if (item != DiscoverFeedSection.values.first)
            const SizedBox(width: 6),
          InkWell(
            key: ValueKey<String>('feed-section-${item.name}'),
            onTap: () => onSelect(item),
            borderRadius: AtsumeRadii.md,
            child: Container(
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 7),
              decoration: BoxDecoration(
                color: item == section
                    ? colors.accent.withValues(alpha: 0.10)
                    : Colors.transparent,
                borderRadius: AtsumeRadii.md,
              ),
              child: Text(
                item.label,
                style: textTheme.labelMedium?.copyWith(
                  fontSize: 12.5,
                  color: item == section ? colors.accent : colors.muted,
                  fontWeight: item == section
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
