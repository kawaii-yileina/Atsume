import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../../favorites/model/favorite_status.dart';
import '../model/mine_models.dart';

/// 「我的」左侧导航：收藏、观看记录、下载。
class MineSectionRail extends StatelessWidget {
  const MineSectionRail({
    super.key,
    required this.section,
    required this.onSelected,
  });

  final MineSection section;
  final ValueChanged<MineSection> onSelected;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return SizedBox(
      width: 176,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text('我的', style: textTheme.labelSmall),
          const SizedBox(height: 8),
          for (final item in MineSection.values)
            InkWell(
              onTap: () => onSelected(item),
              hoverColor: colors.hairline.withValues(alpha: 0.45),
              borderRadius: AtsumeRadii.md,
              child: AnimatedContainer(
                duration: AtsumeDurations.fast,
                width: double.infinity,
                padding: const EdgeInsets.symmetric(
                  horizontal: 10,
                  vertical: 7,
                ),
                decoration: BoxDecoration(
                  color: item == section
                      ? colors.accent.withValues(alpha: 0.10)
                      : Colors.transparent,
                  borderRadius: AtsumeRadii.md,
                ),
                child: Text(
                  item.label,
                  style: textTheme.bodyMedium?.copyWith(
                    fontSize: 12.5,
                    color: item == section ? colors.accent : colors.muted,
                  ),
                ),
              ),
            ),
          const SizedBox(height: 22),
          Container(height: 1, color: colors.hairline),
          const SizedBox(height: 16),
          Text(
            '收藏按 Kazumi 的方式分为想看、在看、看过；\n状态右侧的下拉可按内容类型筛选。',
            style: textTheme.bodySmall?.copyWith(fontSize: 11.5),
          ),
        ],
      ),
    );
  }
}

class MineSectionHeader extends StatelessWidget {
  const MineSectionHeader({
    super.key,
    required this.title,
    required this.count,
  });

  final String title;
  final String count;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      padding: const EdgeInsets.only(bottom: 8),
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: colors.ink)),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.end,
        children: <Widget>[
          Expanded(
            child: Text(
              title,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: textTheme.displaySmall?.copyWith(
                fontSize: 20,
                height: 1.3,
              ),
            ),
          ),
          const SizedBox(width: 16),
          Text(count, style: textTheme.labelSmall),
        ],
      ),
    );
  }
}

class MineStatusChip extends StatelessWidget {
  const MineStatusChip({
    super.key,
    required this.status,
    required this.selected,
    required this.onTap,
  });

  final FavoriteStatus status;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return InkWell(
      onTap: onTap,
      borderRadius: AtsumeRadii.pill,
      child: AnimatedContainer(
        duration: AtsumeDurations.fast,
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 7),
        decoration: BoxDecoration(
          color: selected ? colors.accent : colors.panel,
          border: Border.all(color: selected ? colors.accent : colors.hairline),
          borderRadius: AtsumeRadii.pill,
        ),
        child: Text(
          status.label,
          style: textTheme.bodySmall?.copyWith(
            fontSize: 12.5,
            color: selected ? colors.onAccent : colors.ink,
          ),
        ),
      ),
    );
  }
}
