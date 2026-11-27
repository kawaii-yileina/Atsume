import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';

/// 整页错误态：没有缓存可展示时的最后兜底。
class DiscoverFullErrorState extends StatelessWidget {
  const DiscoverFullErrorState({
    super.key,
    required this.message,
    required this.onRetry,
  });

  final String message;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Center(
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 420),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            Icon(Icons.cloud_off_outlined, size: 26, color: colors.muted),
            const SizedBox(height: 14),
            Text(
              '发现页没有加载出来',
              style: textTheme.titleMedium?.copyWith(fontSize: 15),
            ),
            const SizedBox(height: 6),
            Text(
              message,
              textAlign: TextAlign.center,
              style: textTheme.bodySmall?.copyWith(
                fontSize: 12,
                color: colors.muted,
              ),
            ),
            const SizedBox(height: 16),
            OutlinedButton(
              onPressed: onRetry,
              style: OutlinedButton.styleFrom(
                foregroundColor: colors.accent,
                side: BorderSide(color: colors.strong),
              ),
              child: const Text('重试'),
            ),
          ],
        ),
      ),
    );
  }
}
