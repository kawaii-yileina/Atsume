import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';

/// 工坊统一的轻提示：贴底居中，不遮挡主内容。
void showStudioMessage(
  BuildContext context,
  String message, {
  bool error = false,
}) {
  if (!context.mounted) {
    return;
  }
  final colors = Theme.of(context).extension<AtsumeColors>()!;
  ScaffoldMessenger.of(context)
    ..hideCurrentSnackBar()
    ..showSnackBar(
      SnackBar(
        content: Text(message),
        width: 420,
        behavior: SnackBarBehavior.floating,
        backgroundColor: error ? colors.danger : colors.ink,
        shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
      ),
    );
}

/// 二次确认：删除、启用、回退都要说清后果。
Future<bool> confirmStudioAction(
  BuildContext context, {
  required String title,
  required String message,
  required String confirmLabel,
  bool danger = false,
}) async {
  final colors = Theme.of(context).extension<AtsumeColors>()!;
  final result = await showDialog<bool>(
    context: context,
    builder: (dialogContext) => AlertDialog(
      backgroundColor: colors.panel,
      shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.lg),
      title: Text(title),
      content: Text(message),
      actions: <Widget>[
        TextButton(
          onPressed: () => Navigator.of(dialogContext).pop(false),
          child: const Text('取消'),
        ),
        TextButton(
          onPressed: () => Navigator.of(dialogContext).pop(true),
          style: TextButton.styleFrom(
            foregroundColor: danger ? colors.danger : colors.accent,
          ),
          child: Text(confirmLabel),
        ),
      ],
    ),
  );
  return result == true;
}

/// 需要用户注意的说明块：模型未配置、脚本已覆盖内置版本等。
class StudioCallout extends StatelessWidget {
  const StudioCallout({
    super.key,
    required this.title,
    required this.message,
    this.actionLabel,
    this.onAction,
    this.tone = StudioCalloutTone.notice,
  });

  final String title;
  final String message;
  final String? actionLabel;
  final VoidCallback? onAction;
  final StudioCalloutTone tone;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final accent = switch (tone) {
      StudioCalloutTone.notice => colors.accent,
      StudioCalloutTone.danger => colors.danger,
    };

    return Container(
      width: double.infinity,
      decoration: BoxDecoration(
        color: colors.panel,
        border: Border.all(color: colors.hairline),
        borderRadius: AtsumeRadii.md,
      ),
      clipBehavior: Clip.antiAlias,
      child: Stack(
        children: <Widget>[
          Positioned(
            left: 0,
            top: 0,
            bottom: 0,
            child: Container(width: 2, color: accent),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(18, 13, 16, 14),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Text(
                        title,
                        style: textTheme.titleMedium?.copyWith(
                          fontSize: 13.5,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                      const SizedBox(height: 5),
                      Text(message, style: textTheme.bodySmall),
                    ],
                  ),
                ),
                if (actionLabel != null && onAction != null) ...<Widget>[
                  const SizedBox(width: 16),
                  OutlinedButton(
                    onPressed: onAction,
                    style: OutlinedButton.styleFrom(
                      foregroundColor: accent,
                      side: BorderSide(color: accent),
                      shape: const RoundedRectangleBorder(
                        borderRadius: AtsumeRadii.md,
                      ),
                      padding: const EdgeInsets.symmetric(
                        horizontal: 14,
                        vertical: 9,
                      ),
                      minimumSize: Size.zero,
                      tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                    ),
                    child: Text(actionLabel!),
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }
}

enum StudioCalloutTone { notice, danger }

/// 分区标题：细底线 + 右侧动作，沿用索引页的目录感。
class StudioSectionHeader extends StatelessWidget {
  const StudioSectionHeader({
    super.key,
    required this.title,
    this.subtitle = '',
    this.trailing = const <Widget>[],
  });

  final String title;
  final String subtitle;
  final List<Widget> trailing;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      padding: const EdgeInsets.only(bottom: 10),
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: colors.ink)),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.end,
        children: <Widget>[
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  title,
                  style: textTheme.displaySmall?.copyWith(
                    fontSize: 19,
                    height: 1.3,
                  ),
                ),
                if (subtitle.isNotEmpty) ...<Widget>[
                  const SizedBox(height: 4),
                  Text(
                    subtitle,
                    style: textTheme.bodySmall?.copyWith(fontSize: 12),
                  ),
                ],
              ],
            ),
          ),
          if (trailing.isNotEmpty) ...<Widget>[
            const SizedBox(width: 16),
            Wrap(spacing: 8, runSpacing: 8, children: trailing),
          ],
        ],
      ),
    );
  }
}

/// 小标签：类型、来源、检查结果。不用彩色底，避免后台感。
class StudioTag extends StatelessWidget {
  const StudioTag({
    super.key,
    required this.label,
    this.tone = StudioTagTone.neutral,
  });

  final String label;
  final StudioTagTone tone;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final color = switch (tone) {
      StudioTagTone.neutral => colors.muted,
      StudioTagTone.accent => colors.accent,
      StudioTagTone.danger => colors.danger,
      StudioTagTone.faint => colors.strong,
    };

    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 2),
      decoration: BoxDecoration(
        border: Border.all(color: colors.hairline),
        borderRadius: AtsumeRadii.xs,
      ),
      child: Text(
        label,
        style: textTheme.labelSmall?.copyWith(
          fontSize: 10,
          letterSpacing: 0.6,
          color: color,
        ),
      ),
    );
  }
}

enum StudioTagTone { neutral, accent, danger, faint }

/// 通用空状态。
class StudioEmptyState extends StatelessWidget {
  const StudioEmptyState({
    super.key,
    required this.title,
    required this.message,
    this.actions = const <Widget>[],
  });

  final String title;
  final String message;
  final List<Widget> actions;

  @override
  Widget build(BuildContext context) {
    final textTheme = Theme.of(context).textTheme;

    return Padding(
      padding: const EdgeInsets.only(top: 30),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(title, style: textTheme.titleMedium?.copyWith(fontSize: 15)),
          const SizedBox(height: 8),
          Text(message, style: textTheme.bodySmall),
          if (actions.isNotEmpty) ...<Widget>[
            const SizedBox(height: 18),
            Wrap(spacing: 8, runSpacing: 8, children: actions),
          ],
        ],
      ),
    );
  }
}
