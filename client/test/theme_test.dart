import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:atsume/design/theme.dart';
import 'package:atsume/design/tokens.dart';

void main() {
  test('浅色主题挂载语义颜色', () {
    final theme = buildAtsumeTheme(AtsumePalette.light);
    final colors = theme.extension<AtsumeColors>();

    expect(theme.brightness, Brightness.light);
    expect(colors, isNotNull);
    expect(colors!.ground, const Color(0xFFECEDE8));
    expect(theme.scaffoldBackgroundColor, AtsumePalette.light.ground);
  });

  test('深色色板已预埋且与浅色区分', () {
    final theme = buildAtsumeTheme(AtsumePalette.dark);
    final colors = theme.extension<AtsumeColors>();

    expect(theme.brightness, Brightness.dark);
    expect(colors!.ground, AtsumePalette.dark.ground);
    expect(colors.ground, isNot(AtsumePalette.light.ground));
  });
}
