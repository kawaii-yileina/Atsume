import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';

/// 图库加载时的占位网格。
class GallerySkeleton extends StatelessWidget {
  const GallerySkeleton({super.key});

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;

    return LayoutBuilder(
      builder: (context, constraints) {
        final columns = (constraints.maxWidth / 210).floor().clamp(2, 5);
        final width = (constraints.maxWidth - (columns - 1) * 16) / columns;
        return Wrap(
          spacing: 16,
          runSpacing: 24,
          children: <Widget>[
            for (var i = 0; i < columns * 2; i++)
              SizedBox(
                width: width,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    AspectRatio(
                      aspectRatio: 3 / 4,
                      child: DecoratedBox(
                        decoration: BoxDecoration(
                          color: colors.panel,
                          borderRadius: AtsumeRadii.md,
                        ),
                      ),
                    ),
                    const SizedBox(height: 10),
                    Container(
                      height: 11,
                      width: width * 0.72,
                      decoration: BoxDecoration(
                        color: colors.panel,
                        borderRadius: AtsumeRadii.sm,
                      ),
                    ),
                    const SizedBox(height: 7),
                    Container(
                      height: 9,
                      width: width * 0.4,
                      decoration: BoxDecoration(
                        color: colors.panel,
                        borderRadius: AtsumeRadii.sm,
                      ),
                    ),
                  ],
                ),
              ),
          ],
        );
      },
    );
  }
}
