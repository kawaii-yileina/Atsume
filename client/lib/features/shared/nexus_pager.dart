import 'package:material_ui/material_ui.dart';

import '../../design/tokens.dart';

/// 搜索页与图库页共用的翻页控件。
///
/// 两处原先各有一份逐字相同的实现；这里保留原来的尺寸和文案，
/// 只把“上一页 / 下一页”的行为通过回调交给调用方。
class NexusPager extends StatelessWidget {
  const NexusPager({
    super.key,
    required this.current,
    required this.hasPrevious,
    required this.hasNext,
    required this.onPrevious,
    required this.onNext,
  });

  final int current;
  final bool hasPrevious;
  final bool hasNext;
  final VoidCallback onPrevious;
  final VoidCallback onNext;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    Widget action(String label, bool enabled, VoidCallback onTap) {
      return TextButton(
        onPressed: enabled ? onTap : null,
        style: TextButton.styleFrom(
          foregroundColor: colors.ink,
          disabledForegroundColor: colors.muted.withValues(alpha: 0.4),
          padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
          minimumSize: Size.zero,
          tapTargetSize: MaterialTapTargetSize.shrinkWrap,
          textStyle: textTheme.bodySmall,
        ),
        child: Text(label),
      );
    }

    return Row(
      children: <Widget>[
        action('← 上一页', hasPrevious, onPrevious),
        const SizedBox(width: 6),
        Text('第 $current 页', style: textTheme.labelSmall),
        const SizedBox(width: 6),
        action('下一页 →', hasNext, onNext),
      ],
    );
  }
}
