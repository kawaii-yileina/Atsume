import 'package:material_ui/material_ui.dart';

import '../../design/tokens.dart';

/// 所有页面共用的品牌行。
///
/// 窄窗口下只保留主字标，避免顶栏为了品牌名牺牲导航和搜索框。
class BrandHeader extends StatelessWidget {
  const BrandHeader({super.key, this.trailing, this.compact = false});

  final Widget? trailing;
  final bool compact;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Row(
      mainAxisSize: compact ? MainAxisSize.min : MainAxisSize.max,
      children: <Widget>[
        Text(
          'NEXUSSEARCH',
          style: (textTheme.displaySmall ?? const TextStyle()).copyWith(
            fontSize: compact ? 13 : 14,
            fontWeight: FontWeight.w500,
            letterSpacing: compact ? 2.4 : 3.4,
          ),
        ),
        if (!compact) ...<Widget>[
          const SizedBox(width: 10),
          Text(
            'DESKTOP',
            style: (textTheme.labelSmall ?? const TextStyle()).copyWith(
              fontSize: 9,
              letterSpacing: 1.8,
              color: colors.muted,
            ),
          ),
          const SizedBox(width: 12),
        ],
        ?trailing,
      ],
    );
  }
}
