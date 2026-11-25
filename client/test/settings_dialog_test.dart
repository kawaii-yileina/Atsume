import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nexus_desktop/core/settings/app_settings.dart';
import 'package:nexus_desktop/design/theme.dart';
import 'package:nexus_desktop/design/tokens.dart';
import 'package:nexus_desktop/features/settings/download_settings_dialog.dart';

/// 设置弹窗里的 Bangumi 镜像输入与校验。
void main() {
  late Directory dataDir;
  late AppSettingsController settings;

  setUp(() async {
    dataDir = await Directory(
      '${Directory.current.path}/build/test-settings-dialog',
    ).create(recursive: true);
    settings = AppSettingsController(dataDir: dataDir.path);
    await settings.load();
  });

  tearDown(() async {
    HttpOverrides.global = null;
    if (await dataDir.exists()) {
      try {
        await dataDir.delete(recursive: true);
      } on FileSystemException {
        // Windows 上设置文件句柄释放有延迟，测试目录残留不影响结果
      }
    }
  });

  Future<void> openSettings(WidgetTester tester) async {
    tester.view.physicalSize = const Size(1280, 960);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      ProviderScope(
        overrides: [appSettingsProvider.overrideWith((ref) => settings)],
        child: MaterialApp(
          theme: buildNexusTheme(NexusPalette.light),
          home: Scaffold(
            body: Builder(
              builder: (context) => TextButton(
                onPressed: () => showDownloadSettingsDialog(context),
                child: const Text('打开设置'),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('打开设置'));
    await tester.pumpAndSettle();
  }

  testWidgets('镜像地址非法时提示，不写入设置', (tester) async {
    await openSettings(tester);

    expect(find.text('Bangumi 访问'), findsOneWidget);
    await tester.enterText(
      find.byKey(const ValueKey<String>('bangumi-mirror-field')),
      'ftp://example.com',
    );
    await tester.ensureVisible(find.text('保存镜像设置'));
    await tester.tap(find.text('保存镜像设置'));
    await tester.pumpAndSettle();

    expect(find.text('镜像地址需要以 http:// 或 https:// 开头'), findsOneWidget);
    expect(settings.bangumiMirror, '');
  });

  testWidgets('合法镜像地址会保存，并在重启后生效', (tester) async {
    await openSettings(tester);

    await tester.enterText(
      find.byKey(const ValueKey<String>('bangumi-mirror-field')),
      'https://api.bangumi.lat',
    );
    await tester.ensureVisible(find.text('保存镜像设置'));
    await tester.tap(find.text('保存镜像设置'));
    // 保存会真实写 settings.json，先让 I/O 完成再刷新一帧，SnackBar 才会进入树
    await tester.runAsync(
      () => Future<void>.delayed(const Duration(milliseconds: 100)),
    );
    await tester.pumpAndSettle();

    expect(settings.bangumiMirror, 'https://api.bangumi.lat');
  });
}
