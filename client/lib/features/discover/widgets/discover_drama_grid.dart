import 'package:material_ui/material_ui.dart';

import '../model/discover_models.dart';
import 'discover_drama_card.dart';

/// 自适应列数的影视网格，列数规则与番剧保持一致。
class DiscoverDramaGrid extends StatelessWidget {
  const DiscoverDramaGrid({
    super.key,
    required this.items,
    required this.onOpen,
  });

  final List<DiscoverDrama> items;
  final ValueChanged<DiscoverDrama> onOpen;

  @override
  Widget build(BuildContext context) {
    return LayoutBuilder(
      builder: (context, constraints) {
        final width = constraints.maxWidth;
        final columns = width >= 1240
            ? 7
            : width >= 1060
            ? 6
            : width >= 880
            ? 5
            : width >= 700
            ? 4
            : width >= 520
            ? 3
            : 2;
        const spacing = 20.0;
        final itemWidth = (width - spacing * (columns - 1)) / columns;
        return GridView.builder(
          shrinkWrap: true,
          physics: const NeverScrollableScrollPhysics(),
          padding: EdgeInsets.zero,
          itemCount: items.length,
          gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
            crossAxisCount: columns,
            crossAxisSpacing: spacing,
            mainAxisSpacing: 24,
            // 标题两行 + 元信息一行 + 年份/地区与更新时间一行
            mainAxisExtent: itemWidth * 1.5 + 106,
          ),
          itemBuilder: (context, index) {
            final drama = items[index];
            return DiscoverDramaCard(drama: drama, onTap: () => onOpen(drama));
          },
        );
      },
    );
  }
}
