import 'package:material_ui/material_ui.dart';

import '../../../../design/tokens.dart';

/// 详情页内的块级状态：标题、说明和一个操作。
class WorkDetailInlineState extends StatelessWidget {
  const WorkDetailInlineState({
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
      padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 30),
      decoration: BoxDecoration(
        color: colors.panel,
        borderRadius: AtsumeRadii.lg,
        border: Border.all(color: colors.hairline),
      ),
      child: Column(
        children: <Widget>[
          Text(title, style: textTheme.titleMedium),
          const SizedBox(height: 8),
          Text(
            message,
            textAlign: TextAlign.center,
            style: textTheme.bodySmall?.copyWith(color: colors.muted),
          ),
          const SizedBox(height: 16),
          OutlinedButton(onPressed: onAction, child: Text(actionLabel)),
        ],
      ),
    );
  }
}

/// 超过行数时折叠，避免一篇长评占满整屏；展开后仍优先保证可读性。
class WorkDetailExpandableText extends StatefulWidget {
  const WorkDetailExpandableText({
    super.key,
    required this.text,
    required this.style,
    required this.maxLines,
  });

  final String text;
  final TextStyle? style;
  final int maxLines;

  @override
  State<WorkDetailExpandableText> createState() => _ExpandableTextState();
}

class _ExpandableTextState extends State<WorkDetailExpandableText> {
  bool _expanded = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final style = widget.style ?? DefaultTextStyle.of(context).style;

    return LayoutBuilder(
      builder: (context, constraints) {
        final painter = TextPainter(
          text: TextSpan(text: widget.text, style: style),
          maxLines: widget.maxLines,
          textDirection: Directionality.of(context),
          textScaler: MediaQuery.textScalerOf(context),
        )..layout(maxWidth: constraints.maxWidth);
        final exceeds = painter.didExceedMaxLines;

        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Text(
              widget.text,
              style: style,
              maxLines: _expanded ? null : widget.maxLines,
              overflow: _expanded
                  ? TextOverflow.visible
                  : TextOverflow.ellipsis,
            ),
            if (exceeds || _expanded) ...<Widget>[
              const SizedBox(height: 6),
              InkWell(
                onTap: () => setState(() => _expanded = !_expanded),
                borderRadius: AtsumeRadii.xs,
                child: Padding(
                  padding: const EdgeInsets.symmetric(vertical: 3),
                  child: Text(
                    _expanded ? '收起' : '展开全部',
                    style: textTheme.labelMedium?.copyWith(
                      fontSize: 11.5,
                      color: colors.accent,
                    ),
                  ),
                ),
              ),
            ],
          ],
        );
      },
    );
  }
}
