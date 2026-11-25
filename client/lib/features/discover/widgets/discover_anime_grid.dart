import 'package:material_ui/material_ui.dart';

import '../model/discover_models.dart';
import 'discover_anime_card.dart';

/// 自适应列数的番剧网格；列数按可用宽度决定，避免窄窗口挤成一条。
class DiscoverAnimeGrid extends StatelessWidget {
  const DiscoverAnimeGrid({
    super.key,
    required this.items,
    required this.isWatching,
    required this.onOpen,
    this.showYear = false,
  });

  final List<DiscoverAnime> items;
  final bool Function(DiscoverAnime anime) isWatching;
  final ValueChanged<DiscoverAnime> onOpen;

  /// 往季卡片在元信息前加年份；当季全是同一年，加了只是噪音。
  final bool showYear;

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
            mainAxisExtent: itemWidth * 1.5 + 106,
          ),
          itemBuilder: (context, index) {
            final anime = items[index];
            return DiscoverAnimeCard(
              anime: anime,
              watching: isWatching(anime),
              showYear: showYear,
              onTap: () => onOpen(anime),
            );
          },
        );
      },
    );
  }
}
