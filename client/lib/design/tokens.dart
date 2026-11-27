import 'package:material_ui/material_ui.dart';

/// 站点色板。
///
/// 深色色板在这一步就定义好，是为了以后切换主题时只换色板，
/// 不去动任何页面代码。第一版只启用 [AtsumePalette.light]。
@immutable
class AtsumePalette {
  const AtsumePalette({
    required this.brightness,
    required this.ground,
    required this.panel,
    required this.ink,
    required this.muted,
    required this.hairline,
    required this.strong,
    required this.accent,
    required this.onAccent,
    required this.danger,
  });

  final Brightness brightness;

  /// 页面底色
  final Color ground;

  /// 悬浮行、抽屉面板等次要表面
  final Color panel;

  /// 主要文字
  final Color ink;

  /// 次要文字与说明
  final Color muted;

  /// 普通分割线
  final Color hairline;

  /// 更重的分割线、输入框底线
  final Color strong;

  /// 强调色（墨蓝）：选中、焦点、进度
  final Color accent;

  /// 强调色上的文字
  final Color onAccent;

  /// 错误与危险操作
  final Color danger;

  /// 方向 B「索引」的浅色纸感配色。
  static const AtsumePalette light = AtsumePalette(
    brightness: Brightness.light,
    ground: Color(0xFFECEDE8),
    panel: Color(0xFFF7F7F4),
    ink: Color(0xFF15181B),
    muted: Color(0xFF5F656B),
    hairline: Color(0xFFD2D4CE),
    strong: Color(0xFFB9BDB5),
    accent: Color(0xFF2B4A6F),
    onAccent: Color(0xFFF7F7F4),
    danger: Color(0xFF8C3B36),
  );

  /// 深色色板：第一版不启用，只作为预埋。
  static const AtsumePalette dark = AtsumePalette(
    brightness: Brightness.dark,
    ground: Color(0xFF101214),
    panel: Color(0xFF16191C),
    ink: Color(0xFFE9E7E1),
    muted: Color(0xFF9AA0A6),
    hairline: Color(0xFF2A2E33),
    strong: Color(0xFF3C4248),
    accent: Color(0xFF8FB0CF),
    onAccent: Color(0xFF101214),
    danger: Color(0xFFD08A84),
  );
}

/// 语义化的颜色集合。
///
/// 页面只允许引用 [AtsumeColors] 里的语义名，禁止写死十六进制，
/// 否则以后加深色模式要逐页返工。
@immutable
class AtsumeColors extends ThemeExtension<AtsumeColors> {
  const AtsumeColors({
    required this.ground,
    required this.panel,
    required this.ink,
    required this.muted,
    required this.hairline,
    required this.strong,
    required this.accent,
    required this.onAccent,
    required this.danger,
  });

  factory AtsumeColors.fromPalette(AtsumePalette palette) {
    return AtsumeColors(
      ground: palette.ground,
      panel: palette.panel,
      ink: palette.ink,
      muted: palette.muted,
      hairline: palette.hairline,
      strong: palette.strong,
      accent: palette.accent,
      onAccent: palette.onAccent,
      danger: palette.danger,
    );
  }

  final Color ground;
  final Color panel;
  final Color ink;
  final Color muted;
  final Color hairline;
  final Color strong;
  final Color accent;
  final Color onAccent;
  final Color danger;

  @override
  AtsumeColors copyWith({
    Color? ground,
    Color? panel,
    Color? ink,
    Color? muted,
    Color? hairline,
    Color? strong,
    Color? accent,
    Color? onAccent,
    Color? danger,
  }) {
    return AtsumeColors(
      ground: ground ?? this.ground,
      panel: panel ?? this.panel,
      ink: ink ?? this.ink,
      muted: muted ?? this.muted,
      hairline: hairline ?? this.hairline,
      strong: strong ?? this.strong,
      accent: accent ?? this.accent,
      onAccent: onAccent ?? this.onAccent,
      danger: danger ?? this.danger,
    );
  }

  @override
  AtsumeColors lerp(ThemeExtension<AtsumeColors>? other, double t) {
    if (other is! AtsumeColors) {
      return this;
    }
    return AtsumeColors(
      ground: Color.lerp(ground, other.ground, t)!,
      panel: Color.lerp(panel, other.panel, t)!,
      ink: Color.lerp(ink, other.ink, t)!,
      muted: Color.lerp(muted, other.muted, t)!,
      hairline: Color.lerp(hairline, other.hairline, t)!,
      strong: Color.lerp(strong, other.strong, t)!,
      accent: Color.lerp(accent, other.accent, t)!,
      onAccent: Color.lerp(onAccent, other.onAccent, t)!,
      danger: Color.lerp(danger, other.danger, t)!,
    );
  }
}

/// 字体：全部使用 Windows 自带字体，不随包分发字体文件。
abstract final class AtsumeFonts {
  /// 标题与数字感较强的小标题
  static const String display = 'Bahnschrift';

  /// 正文
  static const String body = 'Segoe UI Variable Text';

  /// 时间、编号、路径等需要等宽对齐的内容
  static const String mono = 'Cascadia Mono';

  /// Win10 没有 Segoe UI Variable 时的退路
  static const List<String> displayFallback = <String>[
    'Segoe UI',
    'Microsoft YaHei',
  ];
  static const List<String> bodyFallback = <String>[
    'Segoe UI',
    'Microsoft YaHei',
  ];
  static const List<String> monoFallback = <String>[
    'Consolas',
    'Microsoft YaHei',
  ];
}

/// 间距以 4 为步长，页面统一从这里取值。
abstract final class AtsumeSpacing {
  static const double xs = 4;
  static const double sm = 8;
  static const double md = 12;
  static const double lg = 16;
  static const double xl = 24;
  static const double xxl = 40;
  static const double huge = 64;
}

/// 圆角以 4 为步长递进；可点区域、图片和浮层统一从这里取值。
///
/// 方向是“圆润、柔和、克制”，不是全站直角；只有进度条等本身有明确几何语义的
/// 元素才使用小圆角，页面容器和交互面一律使用 [sm] 以上的圆角。
abstract final class AtsumeRadii {
  static const double xsValue = 6;
  static const double smValue = 8;
  static const double mdValue = 12;
  static const double lgValue = 16;
  static const double xlValue = 20;

  static const BorderRadius xs = BorderRadius.all(Radius.circular(xsValue));
  static const BorderRadius sm = BorderRadius.all(Radius.circular(smValue));
  static const BorderRadius md = BorderRadius.all(Radius.circular(mdValue));
  static const BorderRadius lg = BorderRadius.all(Radius.circular(lgValue));
  static const BorderRadius xl = BorderRadius.all(Radius.circular(xlValue));
  static const BorderRadius pill = BorderRadius.all(Radius.circular(999));

  /// 仅保留给必须保持直角的内部几何，不用于页面容器和按钮。
  static const BorderRadius none = BorderRadius.zero;
}

/// 动效时长：足够短，不抢注意力。
abstract final class AtsumeDurations {
  static const Duration fast = Duration(milliseconds: 120);
  static const Duration base = Duration(milliseconds: 220);
}
