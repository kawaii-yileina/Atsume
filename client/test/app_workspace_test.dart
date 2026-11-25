import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nexus_desktop/core/settings/app_settings.dart';
import 'package:nexus_desktop/core/backend/backend_controller.dart';
import 'package:nexus_desktop/core/backend/local_api_client.dart';
import 'package:nexus_desktop/design/theme.dart';
import 'package:nexus_desktop/design/tokens.dart';
import 'package:nexus_desktop/features/catalog/data/catalog_repository.dart';
import 'package:nexus_desktop/features/catalog/search_page.dart';
import 'package:nexus_desktop/features/discover/data/discover_repository.dart';
import 'package:nexus_desktop/features/gallery/data/gallery_repository.dart';
import 'package:nexus_desktop/features/shared/app_workspace.dart';
import 'package:nexus_desktop/features/shared/site_top_bar.dart';

import 'fake_catalog_repository.dart';
import 'fake_discover_repository.dart';
import 'fake_gallery_repository.dart';

void main() {
  testWidgets('在索引与图库之间切换时保留各自的搜索输入', (tester) async {
    tester.view.physicalSize = const Size(1440, 900);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          // 工作区会同时构建工坊和「我的」；这里用固定端口客户端让未覆盖的
          // 请求快速失败，避免测试环境真的去拉起本地 Java 进程。
          localApiClientProvider.overrideWithValue(
            const LocalApiClient(port: 1),
          ),
          catalogRepositoryProvider.overrideWithValue(FakeCatalogRepository()),
          galleryRepositoryProvider.overrideWithValue(FakeGalleryRepository()),
          discoverRepositoryProvider.overrideWithValue(
            FakeDiscoverRepository(),
          ),
        ],
        child: MaterialApp(
          theme: buildNexusTheme(NexusPalette.light),
          home: const AppWorkspace(initialSection: SiteSection.catalog),
        ),
      ),
    );
    await tester.pumpAndSettle();

    final catalogField = find.descendant(
      of: find.byType(CatalogSearchPage, skipOffstage: false),
      matching: find.byType(TextField, skipOffstage: false),
    );
    await tester.enterText(catalogField, '芙莉莲');
    await tester.testTextInput.receiveAction(TextInputAction.done);
    await tester.pumpAndSettle();

    await tester.tap(find.text('图库'));
    await tester.pumpAndSettle();
    expect(find.text('输入关键词开始浏览'), findsOneWidget);

    await tester.tap(find.text('搜索'));
    await tester.pumpAndSettle();

    final field = tester.widget<TextField>(catalogField);
    expect(field.controller?.text, '芙莉莲');
  });

  testWidgets('低内存模式下切走页签会释放上一页的输入状态', (tester) async {
    tester.view.physicalSize = const Size(1440, 900);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    final dataDir = Directory(
      '${Directory.current.path}/build/test-workspace-low-memory',
    );
    addTearDown(() {
      if (dataDir.existsSync()) {
        dataDir.deleteSync(recursive: true);
      }
    });
    final settings = AppSettingsController(dataDir: dataDir.path);
    // testWidgets 默认运行在伪时钟里，真实文件读写要放到 runAsync 中，否则会一直等待。
    await tester.runAsync(() async {
      await settings.load();
      await settings.updateLowMemoryMode(true);
    });

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          appSettingsProvider.overrideWith((ref) => settings),
          localApiClientProvider.overrideWithValue(
            const LocalApiClient(port: 1),
          ),
          catalogRepositoryProvider.overrideWithValue(FakeCatalogRepository()),
          galleryRepositoryProvider.overrideWithValue(FakeGalleryRepository()),
          discoverRepositoryProvider.overrideWithValue(
            FakeDiscoverRepository(),
          ),
        ],
        child: MaterialApp(
          theme: buildNexusTheme(NexusPalette.light),
          home: const AppWorkspace(initialSection: SiteSection.catalog),
        ),
      ),
    );
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 200));

    final catalogField = find.descendant(
      of: find.byType(CatalogSearchPage),
      matching: find.byType(TextField),
    );
    await tester.enterText(catalogField, '芙莉莲');
    await tester.pump();

    await tester.tap(find.text('图库'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 200));
    // 低内存模式下离开索引页会销毁它，所以图库里不应该还有索引页
    expect(find.byType(CatalogSearchPage), findsNothing);

    await tester.tap(find.text('搜索'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 200));
    final field = tester.widget<TextField>(
      find.descendant(
        of: find.byType(CatalogSearchPage),
        matching: find.byType(TextField),
      ),
    );
    expect(field.controller?.text, isEmpty);
  });
}
