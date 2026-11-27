import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';

/// 发现页的空状态：说明原因，并给出一个明确的下一步。
class DiscoverEmptyBlock extends StatelessWidget {
  const DiscoverEmptyBlock({
    super.key,
    required this.title,
    required this.message,
    required this.actionLabel,
    required this.onAction,
  });

  final String title;
  final String message;
  final String actionLabel;
  final VoidCallback onAction;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      width: double.infinity,
      padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 30),
      decoration: BoxDecoration(
        borderRadius: AtsumeRadii.lg,
        border: Border.all(color: colors.hairline),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(title, style: textTheme.titleMedium?.copyWith(fontSize: 14)),
          const SizedBox(height: 6),
          Text(
            message,
            style: textTheme.bodySmall?.copyWith(
              fontSize: 12,
              color: colors.muted,
            ),
          ),
          const SizedBox(height: 14),
          OutlinedButton(
            onPressed: onAction,
            style: OutlinedButton.styleFrom(
              foregroundColor: colors.accent,
              side: BorderSide(color: colors.strong),
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
            ),
            child: Text(actionLabel),
          ),
        ],
      ),
    );
  }
}
