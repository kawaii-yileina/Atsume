import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../controller/studio_controller.dart';
import '../model/studio_models.dart';

/// 各内容类型的可用源数量。
///
/// 点有源的类型会筛到对应脚本源；点没有源的类型直接进入接入区。
class DomainBridge extends StatelessWidget {
  const DomainBridge({super.key, required this.controller});

  final StudioController controller;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 10),
      decoration: BoxDecoration(
        border: Border(
          top: BorderSide(color: colors.hairline),
          bottom: BorderSide(color: colors.hairline),
        ),
      ),
      child: Row(
        children: <Widget>[
          Padding(
            padding: const EdgeInsets.only(left: 6, right: 22),
            child: Text('内容类型', style: textTheme.labelSmall),
          ),
          Expanded(
            child: LayoutBuilder(
              builder: (context, constraints) {
                return Wrap(
                  spacing: 0,
                  runSpacing: 8,
                  children: <Widget>[
                    for (final domain in ScriptDomain.values)
                      _DomainNode(
                        domain: domain,
                        count: controller.countForDomain(domain),
                        selected:
                            controller.section == StudioSection.sources &&
                            controller.domainFilter == domain,
                        onTap: () {
                          final count = controller.countForDomain(domain);
                          if (count == 0) {
                            controller.startComposeForDomain(domain);
                          } else {
                            controller.showSourcesOfDomain(domain);
                          }
                        },
                      ),
                  ],
                );
              },
            ),
          ),
          if (controller.failingSourceCount > 0) ...<Widget>[
            const SizedBox(width: 12),
            Text(
              '${controller.failingSourceCount} 个源异常',
              style: textTheme.labelSmall?.copyWith(color: colors.danger),
            ),
          ],
        ],
      ),
    );
  }
}

class _DomainNode extends StatefulWidget {
  const _DomainNode({
    required this.domain,
    required this.count,
    required this.selected,
    required this.onTap,
  });

  final ScriptDomain domain;
  final int count;
  final bool selected;
  final VoidCallback onTap;

  @override
  State<_DomainNode> createState() => _DomainNodeState();
}

class _DomainNodeState extends State<_DomainNode> {
  bool _hovered = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final empty = widget.count == 0;

    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => setState(() => _hovered = true),
      onExit: (_) => setState(() => _hovered = false),
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: widget.onTap,
        child: Container(
          width: 122,
          padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 5),
          decoration: BoxDecoration(
            border: Border(left: BorderSide(color: colors.hairline)),
            color: widget.selected
                ? colors.accent.withValues(alpha: 0.07)
                : _hovered
                ? colors.hairline.withValues(alpha: 0.35)
                : Colors.transparent,
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              Row(
                crossAxisAlignment: CrossAxisAlignment.baseline,
                textBaseline: TextBaseline.alphabetic,
                children: <Widget>[
                  Text(
                    empty ? '—' : '${widget.count}',
                    style: textTheme.titleMedium?.copyWith(
                      fontSize: 16,
                      fontFamily: AtsumeFonts.mono,
                      color: empty
                          ? colors.strong
                          : widget.selected
                          ? colors.accent
                          : colors.ink,
                    ),
                  ),
                  const SizedBox(width: 6),
                  Expanded(
                    child: Text(
                      widget.domain.label,
                      style: textTheme.bodySmall?.copyWith(
                        fontSize: 12,
                        color: empty ? colors.muted : colors.ink,
                      ),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 2),
              Text(
                empty ? '待接入' : '可用源',
                style: textTheme.labelSmall?.copyWith(
                  fontSize: 9.5,
                  letterSpacing: 0.8,
                  color: colors.muted,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
