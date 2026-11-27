import 'package:material_ui/material_ui.dart';

import '../../../../design/tokens.dart';

/// 右侧面板统一标题栏：标题 + 关闭。
class TheaterPanelHeader extends StatelessWidget {
  const TheaterPanelHeader({
    super.key,
    required this.title,
    required this.onClose,
  });

  final String title;
  final VoidCallback onClose;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      padding: const EdgeInsets.fromLTRB(22, 16, 12, 14),
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: colors.hairline)),
      ),
      child: Row(
        children: <Widget>[
          Text(title, style: textTheme.titleMedium),
          const Spacer(),
          IconButton(
            onPressed: onClose,
            tooltip: '关闭',
            icon: Icon(Icons.close, size: 18, color: colors.muted),
            padding: EdgeInsets.zero,
            constraints: const BoxConstraints.tightFor(width: 32, height: 32),
            style: IconButton.styleFrom(
              hoverColor: colors.hairline.withValues(alpha: 0.5),
              shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
            ),
          ),
        ],
      ),
    );
  }
}

/// 设置面板里的一级分组标题。
class TheaterSectionTitle extends StatelessWidget {
  const TheaterSectionTitle({
    super.key,
    required this.title,
    this.first = false,
  });

  final String title;
  final bool first;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    return Padding(
      padding: EdgeInsets.only(top: first ? 0 : 6, bottom: 12),
      child: Row(
        children: <Widget>[
          Text(title, style: textTheme.labelSmall),
          const SizedBox(width: 10),
          Expanded(child: Container(height: 1, color: colors.hairline)),
        ],
      ),
    );
  }
}

/// 设置面板里的单个选项。
class TheaterChoiceChip extends StatelessWidget {
  const TheaterChoiceChip({
    super.key,
    required this.label,
    required this.selected,
    required this.onTap,
    this.enabled = true,
  });

  final String label;
  final bool selected;
  final VoidCallback? onTap;
  final bool enabled;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    return InkWell(
      onTap: enabled ? onTap : null,
      borderRadius: AtsumeRadii.sm,
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 120),
        curve: Curves.easeOut,
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 7),
        decoration: BoxDecoration(
          color: selected ? colors.ink : Colors.transparent,
          borderRadius: AtsumeRadii.sm,
          border: Border.all(
            color: selected
                ? colors.ink
                : enabled
                ? colors.hairline
                : colors.hairline.withValues(alpha: 0.5),
          ),
        ),
        child: Text(
          label,
          style: textTheme.bodySmall?.copyWith(
            fontSize: 12,
            color: selected
                ? colors.ground
                : enabled
                ? colors.ink
                : colors.muted,
          ),
        ),
      ),
    );
  }
}

/// 视频信息里的一行“标签：值”。
class TheaterFactRow extends StatelessWidget {
  const TheaterFactRow({super.key, required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 4),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          SizedBox(width: 68, child: Text(label, style: textTheme.labelSmall)),
          Expanded(
            child: Text(
              value,
              style: textTheme.labelMedium?.copyWith(
                fontSize: 11.5,
                height: 1.5,
                color: colors.ink,
              ),
            ),
          ),
        ],
      ),
    );
  }
}
