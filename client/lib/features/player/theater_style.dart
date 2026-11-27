import 'package:material_ui/material_ui.dart';

import '../../design/tokens.dart';

/// 剧场专用颜色。
///
/// 剧场是独立视觉层，不跟随站点主题，也不参与以后的深色模式切换；
/// 浅色纸感只用于右侧设置/选集面板。
abstract final class TheaterColors {
  static const Color background = Color(0xFF08090B);
  static const Color surface = Color(0xFF101317);
  static const Color ink = Color(0xFFEDEAE3);
  static const Color muted = Color(0xFF98A0A8);

  /// 强调色：深色播放器上的墨蓝，和站点主色 #2B4A6F 同族，
  /// 用于进度、播放键、滑杆和选中项。
  static const Color accent = Color(0xFF7FA9D0);

  /// 强调色的悬停/高亮版本，只用于会被鼠标扫过的控件。
  static const Color accentHover = Color(0xFF9CBFDE);
  static const Color line = Color(0x29EDEAE3);
  static const Color scrim = Color(0x9E000000);
}

/// 剧场里的文字样式。
///
/// 控件叠加在画面上，统一加一层文字阴影保证可读性。
abstract final class TheaterText {
  static const List<Shadow> _shadow = <Shadow>[
    Shadow(color: Color(0xCC000000), blurRadius: 3),
  ];

  static const TextStyle series = TextStyle(
    fontFamily: AtsumeFonts.body,
    fontFamilyFallback: AtsumeFonts.bodyFallback,
    fontSize: 15,
    height: 1.35,
    color: TheaterColors.ink,
    shadows: _shadow,
  );

  static const TextStyle episode = TextStyle(
    fontFamily: AtsumeFonts.mono,
    fontFamilyFallback: AtsumeFonts.monoFallback,
    fontSize: 11,
    height: 1.5,
    letterSpacing: 0.8,
    color: Color(0xD1EDEAE3),
    shadows: _shadow,
  );

  static const TextStyle control = TextStyle(
    fontFamily: AtsumeFonts.body,
    fontFamilyFallback: AtsumeFonts.bodyFallback,
    fontSize: 12.5,
    height: 1.3,
    letterSpacing: 0.4,
    color: Color(0xE0EDEAE3),
    shadows: _shadow,
  );

  static const TextStyle clock = TextStyle(
    fontFamily: AtsumeFonts.mono,
    fontFamilyFallback: AtsumeFonts.monoFallback,
    fontSize: 11,
    height: 1.4,
    letterSpacing: 0.5,
    color: Color(0xBFEDEAE3),
    shadows: _shadow,
  );
}
