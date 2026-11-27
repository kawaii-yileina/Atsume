import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';

/// 首次启动、还没有本地榜单时的占位。
///
/// 只有真正没有内容可展示时才出现；有本地快照时直接渲染榜单，不出现任何加载态。
/// 这里刻意不做循环动画：静态骨架 + 一句说明足以表达“正在准备”，也不会制造焦虑。
class DiscoverSkeleton extends StatelessWidget {
  const DiscoverSkeleton({super.key});

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Container(
              width: 14,
              height: 14,
              decoration: BoxDecoration(
                color: colors.accent.withValues(alpha: 0.18),
                borderRadius: BorderRadius.circular(4),
              ),
            ),
            const SizedBox(width: 10),
            Text('正在准备本季榜单', style: textTheme.titleSmall),
          ],
        ),
        const SizedBox(height: 7),
        Text(
          '第一次启动需要多等一会儿，之后就快了；下次会直接显示上次的榜单。',
          style: textTheme.labelSmall?.copyWith(
            fontSize: 11.5,
            color: colors.muted,
          ),
        ),
        const SizedBox(height: 20),
        LayoutBuilder(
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
              itemCount: columns * 2,
              gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                crossAxisCount: columns,
                crossAxisSpacing: spacing,
                mainAxisSpacing: 24,
                mainAxisExtent: itemWidth * 1.5 + 106,
              ),
              itemBuilder: (context, index) {
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    AspectRatio(
                      aspectRatio: 2 / 3,
                      child: DecoratedBox(
                        decoration: BoxDecoration(
                          color: colors.panel,
                          borderRadius: AtsumeRadii.md,
                          border: Border.all(color: colors.hairline),
                        ),
                      ),
                    ),
                    const SizedBox(height: 12),
                    DiscoverSkeletonBar(width: itemWidth * 0.72),
                    const SizedBox(height: 8),
                    DiscoverSkeletonBar(width: itemWidth * 0.45, height: 9),
                  ],
                );
              },
            );
          },
        ),
      ],
    );
  }
}

/// 骨架里的一条占位文字。
class DiscoverSkeletonBar extends StatelessWidget {
  const DiscoverSkeletonBar({super.key, required this.width, this.height = 11});

  final double width;
  final double height;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    return Container(
      width: width,
      height: height,
      decoration: BoxDecoration(
        color: colors.panel,
        borderRadius: BorderRadius.circular(height / 2),
        border: Border.all(color: colors.hairline),
      ),
    );
  }
}
