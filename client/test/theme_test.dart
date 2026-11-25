import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nexus_desktop/design/theme.dart';
import 'package:nexus_desktop/design/tokens.dart';

void main() {
  test('浅色主题挂载语义颜色', () {
    final theme = buildNexusTheme(NexusPalette.light);
    final colors = theme.extension<NexusColors>();

    expect(theme.brightness, Brightness.light);
    expect(colors, isNotNull);
    expect(colors!.ground, const Color(0xFFECEDE8));
    expect(theme.scaffoldBackgroundColor, NexusPalette.light.ground);
  });

  test('深色色板已预埋且与浅色区分', () {
    final theme = buildNexusTheme(NexusPalette.dark);
    final colors = theme.extension<NexusColors>();

    expect(theme.brightness, Brightness.dark);
    expect(colors!.ground, NexusPalette.dark.ground);
    expect(colors.ground, isNot(NexusPalette.light.ground));
  });
}
