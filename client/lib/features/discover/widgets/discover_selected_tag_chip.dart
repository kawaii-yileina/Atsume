import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';

/// 当前生效的筛选条件，每个都可以单独移除。
class DiscoverSelectedTagChip extends StatelessWidget {
  const DiscoverSelectedTagChip({
    super.key,
    required this.groupLabel,
    required this.tag,
    required this.onRemove,
  });

  final String groupLabel;
  final String tag;
  final VoidCallback onRemove;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Semantics(
      label: '$groupLabel：$tag',
      child: Container(
        padding: const EdgeInsets.only(left: 10, right: 2),
        decoration: BoxDecoration(
          color: colors.accent.withValues(alpha: 0.08),
          borderRadius: AtsumeRadii.sm,
          border: Border.all(color: colors.accent.withValues(alpha: 0.22)),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            Text(
              tag,
              style: textTheme.labelMedium?.copyWith(
                fontSize: 11.5,
                color: colors.accent,
              ),
            ),
            const SizedBox(width: 2),
            Tooltip(
              message: '移除「$tag」',
              child: InkWell(
                onTap: onRemove,
                borderRadius: AtsumeRadii.sm,
                child: Padding(
                  padding: const EdgeInsets.all(4),
                  child: Icon(
                    Icons.close_rounded,
                    size: 13,
                    color: colors.accent,
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
