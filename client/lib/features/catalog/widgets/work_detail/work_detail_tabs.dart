import 'package:material_ui/material_ui.dart';

import '../../../../design/tokens.dart';

/// 详情页页签。角色是用户确认要做的第三块，其余内容等有可靠数据再补。
enum WorkDetailTab { overview, comments, characters }

/// 页签栏：概览 / 吐槽 / 角色。
class WorkDetailTabBar extends StatelessWidget {
  const WorkDetailTabBar({
    super.key,
    required this.active,
    required this.colors,
    required this.onSelected,
  });

  final WorkDetailTab active;
  final AtsumeColors colors;
  final ValueChanged<WorkDetailTab> onSelected;

  @override
  Widget build(BuildContext context) {
    return Row(
      mainAxisAlignment: MainAxisAlignment.center,
      children: <Widget>[
        for (final tab in WorkDetailTab.values) ...<Widget>[
          _TabButton(
            key: ValueKey<String>('detail-tab-${tab.name}'),
            label: switch (tab) {
              WorkDetailTab.overview => '概览',
              WorkDetailTab.comments => '吐槽',
              WorkDetailTab.characters => '角色',
            },
            selected: tab == active,
            colors: colors,
            onTap: () => onSelected(tab),
          ),
          if (tab != WorkDetailTab.values.last) const SizedBox(width: 6),
        ],
      ],
    );
  }
}

class _TabButton extends StatelessWidget {
  const _TabButton({
    super.key,
    required this.label,
    required this.selected,
    required this.colors,
    required this.onTap,
  });

  final String label;
  final bool selected;
  final AtsumeColors colors;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final textTheme = Theme.of(context).textTheme;

    return Semantics(
      selected: selected,
      button: true,
      child: InkWell(
        onTap: onTap,
        borderRadius: AtsumeRadii.sm,
        child: Container(
          height: 40,
          padding: const EdgeInsets.symmetric(horizontal: 18),
          decoration: BoxDecoration(
            border: Border(
              bottom: BorderSide(
                color: selected ? colors.accent : Colors.transparent,
                width: 2,
              ),
            ),
          ),
          alignment: Alignment.center,
          child: Text(
            label,
            style: textTheme.labelMedium?.copyWith(
              fontSize: 13,
              color: selected ? colors.ink : colors.muted,
              fontWeight: selected ? FontWeight.w600 : FontWeight.w400,
            ),
          ),
        ),
      ),
    );
  }
}

/// 固定在顶部的页签栏容器。
class WorkDetailTabBarHeaderDelegate extends SliverPersistentHeaderDelegate {
  const WorkDetailTabBarHeaderDelegate({
    required this.colors,
    required this.child,
  });

  final AtsumeColors colors;
  final Widget child;

  @override
  double get minExtent => 58;

  @override
  double get maxExtent => 58;

  @override
  Widget build(
    BuildContext context,
    double shrinkOffset,
    bool overlapsContent,
  ) {
    return Container(
      color: colors.ground,
      child: Column(
        children: <Widget>[
          Expanded(child: child),
          Container(height: 1, color: colors.hairline),
        ],
      ),
    );
  }

  @override
  bool shouldRebuild(covariant WorkDetailTabBarHeaderDelegate oldDelegate) =>
      true;
}
