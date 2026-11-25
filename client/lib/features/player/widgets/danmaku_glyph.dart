import 'package:flutter_svg/flutter_svg.dart';
import 'package:material_ui/material_ui.dart';

import '../theater_style.dart';

/// 弹幕开关图标。
///
/// 造型与 B 站播放器、Kazumi 一致：电视机轮廓里是「弹」字，
/// 开启时右下角带勾，关闭时右下角带禁用标记。
/// 图形来自 Kazumi 仓库的 `danmaku_on.svg` / `danmaku_off.svg`，
/// 只把勾的颜色换成本项目的强调色，线条颜色换成暖白。
class DanmakuGlyph extends StatelessWidget {
  const DanmakuGlyph({
    super.key,
    required this.on,
    required this.dimmed,
    this.size = 22,
  });

  final bool on;

  /// 当前集没有弹幕或按钮不可点时压暗，表示点了也没反应。
  final bool dimmed;

  final double size;

  @override
  Widget build(BuildContext context) {
    final icon = SvgPicture.asset(
      on ? 'assets/images/danmaku_on.svg' : 'assets/images/danmaku_off.svg',
      width: size,
      height: size,
      // 开启态保留暖白线条 + 金色勾；关闭态统一压成次要色。
      colorFilter: on
          ? null
          : ColorFilter.mode(TheaterColors.muted, BlendMode.srcIn),
    );
    return dimmed ? Opacity(opacity: 0.45, child: icon) : icon;
  }
}
