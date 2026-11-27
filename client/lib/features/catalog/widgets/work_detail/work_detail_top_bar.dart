import 'package:material_ui/material_ui.dart';

import '../../../../design/tokens.dart';
import '../../../shared/brand_header.dart';

/// 详情页顶栏：返回、品牌和当前页面标识。
class WorkDetailTopBar extends StatelessWidget {
  const WorkDetailTopBar({super.key, required this.onBack});

  final VoidCallback onBack;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      height: 66,
      padding: const EdgeInsets.symmetric(horizontal: 40),
      decoration: BoxDecoration(
        color: colors.panel,
        border: Border(bottom: BorderSide(color: colors.strong)),
      ),
      child: Row(
        children: <Widget>[
          IconButton(
            onPressed: onBack,
            tooltip: '返回索引',
            icon: Icon(Icons.arrow_back, size: 20, color: colors.ink),
            padding: EdgeInsets.zero,
            constraints: const BoxConstraints.tightFor(width: 34, height: 34),
            style: IconButton.styleFrom(
              shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.sm),
            ),
          ),
          const SizedBox(width: 18),
          const SizedBox(width: 320, child: BrandHeader()),
          const Spacer(),
          Text('作品详情', style: textTheme.labelSmall),
        ],
      ),
    );
  }
}
