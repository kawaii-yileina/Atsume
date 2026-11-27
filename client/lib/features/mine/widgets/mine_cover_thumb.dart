import 'package:material_ui/material_ui.dart';

import '../../../core/image/atsume_image.dart';
import '../../../design/tokens.dart';

/// 列表里的小封面；没有图时用内容类型文字兜底。
class MineCoverThumb extends StatelessWidget {
  const MineCoverThumb({super.key, required this.url, required this.label});

  final String url;
  final String label;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final fallback = Container(
      color: colors.panel,
      alignment: Alignment.center,
      child: Text(label, style: textTheme.labelSmall),
    );
    if (url.isEmpty) {
      return fallback;
    }
    return AtsumeImage(url, placeholder: fallback, errorWidget: fallback);
  }
}
