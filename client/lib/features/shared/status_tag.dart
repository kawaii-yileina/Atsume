import 'package:material_ui/material_ui.dart';

import '../../design/tokens.dart';

enum StatusTone { idle, active, error }

/// 一行小状态：一个 6px 方块加等宽标签。
///
/// 只表达状态，不做胶囊背景，避免出现后台模板式的彩色徽章。
class StatusTag extends StatelessWidget {
  const StatusTag({
    super.key,
    required this.label,
    this.tone = StatusTone.active,
  });

  final String label;
  final StatusTone tone;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final color = switch (tone) {
      StatusTone.active => colors.accent,
      StatusTone.error => colors.danger,
      StatusTone.idle => colors.strong,
    };

    return Row(
      mainAxisSize: MainAxisSize.min,
      children: <Widget>[
        Container(width: 6, height: 6, color: color),
        const SizedBox(width: 8),
        Text(
          label,
          style: Theme.of(context).textTheme.labelSmall
              ?.copyWith(letterSpacing: 1.4, color: colors.muted),
        ),
      ],
    );
  }
}
