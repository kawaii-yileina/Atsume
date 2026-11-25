import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nexus_desktop/design/theme.dart';
import 'package:nexus_desktop/design/tokens.dart';
import 'package:nexus_desktop/features/shared/site_top_bar.dart';

void main() {
  testWidgets('搜索框只有一层边框，导航选中是软胶囊', (tester) async {
    tester.view.physicalSize = const Size(1440, 900);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    final controller = TextEditingController();
    addTearDown(controller.dispose);

    await tester.pumpWidget(
      MaterialApp(
        theme: buildNexusTheme(NexusPalette.light),
        home: Scaffold(
          body: SiteTopBar(
            active: SiteSection.catalog,
            searchController: controller,
            onSearch: (_) {},
            searchHint: '搜索番剧',
          ),
        ),
      ),
    );

    final field = tester.widget<TextField>(find.byType(TextField));
    // 全局 InputDecorationTheme 带 OutlineInputBorder，搜索框必须逐个关掉，
    // 否则主题的 enabledBorder 会合并回来，出现内外两层圆角框。
    expect(field.decoration!.border, InputBorder.none);
    expect(field.decoration!.enabledBorder, InputBorder.none);
    expect(field.decoration!.focusedBorder, InputBorder.none);
    expect(find.text('Enter'), findsNothing);

    final selected = tester.widget<AnimatedContainer>(
      find.byKey(const ValueKey<String>('site-nav-搜索')),
    );
    final decoration = selected.decoration! as BoxDecoration;
    expect(decoration.borderRadius, NexusRadii.pill);
    expect(decoration.color, isNot(Colors.transparent));

    final unselected = tester.widget<AnimatedContainer>(
      find.byKey(const ValueKey<String>('site-nav-图库')),
    );
    final unselectedDecoration = unselected.decoration! as BoxDecoration;
    expect(unselectedDecoration.color, Colors.transparent);
  });

  testWidgets('1440 逻辑宽度下保留品牌副标', (tester) async {
    tester.view.physicalSize = const Size(1440, 900);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    final controller = TextEditingController();
    addTearDown(controller.dispose);

    await tester.pumpWidget(
      MaterialApp(
        theme: buildNexusTheme(NexusPalette.light),
        home: Scaffold(
          body: SiteTopBar(
            active: SiteSection.gallery,
            searchController: controller,
            onSearch: (_) {},
            searchHint: '搜索图集',
          ),
        ),
      ),
    );

    expect(find.text('DESKTOP'), findsOneWidget);
    final searchRect = tester.getRect(
      find.byKey(const ValueKey<String>('site-search')),
    );
    expect(searchRect.width, greaterThan(200));
    expect(searchRect.right, lessThanOrEqualTo(1440));
    expect(tester.takeException(), isNull);
  });

  testWidgets('960 逻辑宽度下收起品牌副标，并保留完整搜索框', (tester) async {
    tester.view.physicalSize = const Size(960, 600);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    final controller = TextEditingController();
    addTearDown(controller.dispose);

    await tester.pumpWidget(
      MaterialApp(
        theme: buildNexusTheme(NexusPalette.light),
        home: Scaffold(
          body: SiteTopBar(
            active: SiteSection.gallery,
            searchController: controller,
            onSearch: (_) {},
            searchHint: '搜索图集',
          ),
        ),
      ),
    );

    expect(find.text('DESKTOP'), findsNothing);
    expect(find.byType(TextField), findsOneWidget);
    expect(find.text('搜索图集'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('950 逻辑宽度下搜索框和设置按钮都在窗口内', (tester) async {
    tester.view.physicalSize = const Size(950, 700);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    final controller = TextEditingController();
    addTearDown(controller.dispose);

    await tester.pumpWidget(
      MaterialApp(
        theme: buildNexusTheme(NexusPalette.light),
        home: Scaffold(
          body: SiteTopBar(
            active: SiteSection.catalog,
            searchController: controller,
            onSearch: (_) {},
            searchHint: '搜索番剧',
          ),
        ),
      ),
    );

    final searchRect = tester.getRect(
      find.byKey(const ValueKey<String>('site-search')),
    );
    expect(searchRect.width, greaterThanOrEqualTo(100));
    expect(searchRect.right, lessThanOrEqualTo(950));
    expect(find.byIcon(Icons.settings_outlined), findsOneWidget);
    final settingsRect = tester.getRect(find.byIcon(Icons.settings_outlined));
    expect(settingsRect.right, lessThanOrEqualTo(950));
    expect(settingsRect.left, greaterThan(searchRect.right));
    expect(tester.takeException(), isNull);
  });

  testWidgets('820 外宽时顶栏不溢出', (tester) async {
    tester.view.physicalSize = const Size(820, 600);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    final controller = TextEditingController();
    addTearDown(controller.dispose);

    await tester.pumpWidget(
      MaterialApp(
        theme: buildNexusTheme(NexusPalette.light),
        home: Scaffold(
          body: SiteTopBar(
            active: SiteSection.gallery,
            searchController: controller,
            onSearch: (_) {},
            searchHint: '搜索图集',
          ),
        ),
      ),
    );

    expect(find.text('DESKTOP'), findsNothing);
    expect(find.byType(TextField), findsOneWidget);
    final searchRect = tester.getRect(
      find.byKey(const ValueKey<String>('site-search')),
    );
    expect(searchRect.width, greaterThan(0));
    expect(searchRect.left, greaterThanOrEqualTo(0));
    expect(searchRect.right, lessThanOrEqualTo(820));
    expect(tester.takeException(), isNull);
  });
}
