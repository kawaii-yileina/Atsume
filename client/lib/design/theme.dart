import 'package:material_ui/material_ui.dart';

import 'tokens.dart';

/// 构建站点主题。
///
/// 颜色和字体全部由 [AtsumePalette] 推导，页面组件只读语义 token。
/// 深色模式启用时传 [AtsumePalette.dark] 即可，不需要改页面。
ThemeData buildAtsumeTheme(AtsumePalette palette) {
  final colors = AtsumeColors.fromPalette(palette);
  final baseScheme = palette.brightness == Brightness.dark
      ? ColorScheme.dark(
          primary: palette.accent,
          onPrimary: palette.onAccent,
          secondary: palette.accent,
          onSecondary: palette.onAccent,
          surface: palette.ground,
          onSurface: palette.ink,
          error: palette.danger,
          onError: palette.onAccent,
          outline: palette.hairline,
        )
      : ColorScheme.light(
          primary: palette.accent,
          onPrimary: palette.onAccent,
          secondary: palette.accent,
          onSecondary: palette.onAccent,
          surface: palette.ground,
          onSurface: palette.ink,
          error: palette.danger,
          onError: palette.onAccent,
          outline: palette.hairline,
        );

  return ThemeData(
    useMaterial3: true,
    brightness: palette.brightness,
    colorScheme: baseScheme,
    scaffoldBackgroundColor: palette.ground,
    canvasColor: palette.ground,
    dividerColor: palette.hairline,
    textTheme: _buildTextTheme(palette),
    // 桌面端不需要移动端的点击涟漪，悬停与焦点态由组件自己画。
    splashFactory: NoSplash.splashFactory,
    highlightColor: Colors.transparent,
    hoverColor: palette.panel,
    focusColor: palette.accent.withValues(alpha: 0.12),
    scrollbarTheme: ScrollbarThemeData(
      thumbColor: WidgetStatePropertyAll<Color>(palette.strong),
      thickness: const WidgetStatePropertyAll<double>(6),
      radius: Radius.zero,
      crossAxisMargin: 2,
    ),
    textSelectionTheme: TextSelectionThemeData(
      cursorColor: palette.accent,
      selectionColor: palette.accent.withValues(alpha: 0.22),
      selectionHandleColor: palette.accent,
    ),
    tooltipTheme: TooltipThemeData(
      waitDuration: const Duration(milliseconds: 400),
      decoration: BoxDecoration(
        color: palette.ink,
        borderRadius: AtsumeRadii.sm,
      ),
      textStyle: TextStyle(
        fontFamily: AtsumeFonts.mono,
        fontFamilyFallback: AtsumeFonts.monoFallback,
        fontSize: 11,
        height: 1.4,
        color: palette.onAccent,
      ),
    ),
    dialogTheme: DialogThemeData(
      backgroundColor: palette.panel,
      shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.lg),
    ),
    snackBarTheme: SnackBarThemeData(
      behavior: SnackBarBehavior.floating,
      backgroundColor: palette.ink,
      contentTextStyle: TextStyle(
        fontFamily: AtsumeFonts.body,
        fontFamilyFallback: AtsumeFonts.bodyFallback,
        fontSize: 13,
        color: palette.onAccent,
      ),
      shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(
        shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
      ),
    ),
    textButtonTheme: TextButtonThemeData(
      style: TextButton.styleFrom(
        shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.sm),
      ),
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
      ),
    ),
    inputDecorationTheme: InputDecorationTheme(
      border: OutlineInputBorder(
        borderRadius: AtsumeRadii.md,
        borderSide: BorderSide(color: palette.hairline),
      ),
      enabledBorder: OutlineInputBorder(
        borderRadius: AtsumeRadii.md,
        borderSide: BorderSide(color: palette.hairline),
      ),
      focusedBorder: OutlineInputBorder(
        borderRadius: AtsumeRadii.md,
        borderSide: BorderSide(color: palette.accent),
      ),
    ),
    extensions: <ThemeExtension<dynamic>>[colors],
  );
}

TextTheme _buildTextTheme(AtsumePalette palette) {
  TextStyle display(double size, {FontWeight weight = FontWeight.w500}) {
    return TextStyle(
      fontFamily: AtsumeFonts.display,
      fontFamilyFallback: AtsumeFonts.displayFallback,
      fontSize: size,
      fontWeight: weight,
      height: 1.35,
      letterSpacing: size * 0.03,
      color: palette.ink,
    );
  }

  TextStyle body(double size, Color color, {double height = 1.6}) {
    return TextStyle(
      fontFamily: AtsumeFonts.body,
      fontFamilyFallback: AtsumeFonts.bodyFallback,
      fontSize: size,
      height: height,
      color: color,
    );
  }

  TextStyle mono(double size, Color color, {double letterSpacing = 0.6}) {
    return TextStyle(
      fontFamily: AtsumeFonts.mono,
      fontFamilyFallback: AtsumeFonts.monoFallback,
      fontSize: size,
      height: 1.5,
      letterSpacing: letterSpacing,
      color: color,
    );
  }

  return TextTheme(
    displaySmall: display(18),
    headlineSmall: display(16),
    titleMedium: body(
      15,
      palette.ink,
      height: 1.45,
    ).copyWith(fontWeight: FontWeight.w500),
    bodyLarge: body(14.5, palette.ink, height: 1.65),
    bodyMedium: body(14, palette.ink),
    bodySmall: body(12.5, palette.muted, height: 1.55),
    labelLarge: body(13, palette.ink),
    labelMedium: mono(12, palette.muted),
    labelSmall: mono(10.5, palette.muted, letterSpacing: 1.2),
  );
}
