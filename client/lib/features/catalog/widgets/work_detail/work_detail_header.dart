import 'package:material_ui/material_ui.dart';

import '../../../../design/tokens.dart';

/// 详情页主操作按钮：开始播放 / 查看目录。
class WorkDetailStartPlayButton extends StatelessWidget {
  const WorkDetailStartPlayButton({
    super.key,
    required this.onPressed,
    required this.label,
    required this.icon,
  });

  final VoidCallback onPressed;
  final String label;
  final IconData icon;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return OutlinedButton.icon(
      onPressed: onPressed,
      icon: Icon(icon, size: 20, color: colors.onAccent),
      label: Text(
        label,
        style: textTheme.labelLarge?.copyWith(
          fontSize: 13.5,
          color: colors.onAccent,
        ),
      ),
      style: OutlinedButton.styleFrom(
        backgroundColor: colors.accent,
        foregroundColor: colors.onAccent,
        side: BorderSide(color: colors.accent),
        shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
        padding: const EdgeInsets.symmetric(horizontal: 22, vertical: 16),
        minimumSize: Size.zero,
        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
      ),
    );
  }
}

/// 详情快照提示：只在显示旧内容、且可能已过期或更新失败时出现。
///
/// 源站随时可能加新集，所以这里不承诺“已是最新”，只说明当前内容的更新时间。
class WorkDetailCacheNotice extends StatelessWidget {
  const WorkDetailCacheNotice({
    super.key,
    required this.cachedAt,
    required this.error,
    required this.onRetry,
  });

  final DateTime? cachedAt;
  final String? error;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final failed = error != null;
    final time = _formatCachedAt(cachedAt);
    return Container(
      padding: const EdgeInsets.fromLTRB(14, 10, 12, 10),
      decoration: BoxDecoration(
        color: colors.panel,
        borderRadius: AtsumeRadii.md,
        border: Border.all(color: colors.hairline),
      ),
      child: Row(
        children: <Widget>[
          Icon(
            failed ? Icons.cloud_off_outlined : Icons.autorenew,
            size: 16,
            color: colors.muted,
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Text(
              failed ? '暂时没能获取最新剧集，先显示$time的内容。' : '正在获取最新剧集，先显示$time的内容。',
              style: textTheme.labelSmall?.copyWith(color: colors.muted),
            ),
          ),
          if (failed)
            TextButton(
              onPressed: onRetry,
              style: TextButton.styleFrom(
                padding: const EdgeInsets.symmetric(horizontal: 10),
                minimumSize: const Size(0, 30),
              ),
              child: const Text('重试'),
            ),
        ],
      ),
    );
  }

  /// 只显示到分钟；同一天写“今天”，避免每次都要自己换算日期。
  String _formatCachedAt(DateTime? value) {
    if (value == null) {
      return '上次';
    }
    final local = value.toLocal();
    final now = DateTime.now();
    String two(int number) => number.toString().padLeft(2, '0');
    final clock = '${two(local.hour)}:${two(local.minute)}';
    if (local.year == now.year &&
        local.month == now.month &&
        local.day == now.day) {
      return '今天 $clock';
    }
    return '${two(local.month)}-${two(local.day)} $clock';
  }
}
