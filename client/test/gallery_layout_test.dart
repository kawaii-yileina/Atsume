import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nexus_desktop/design/theme.dart';
import 'package:nexus_desktop/design/tokens.dart';
import 'package:nexus_desktop/features/favorites/data/favorite_repository.dart';
import 'package:nexus_desktop/features/gallery/data/gallery_repository.dart';
import 'package:nexus_desktop/features/gallery/gallery_page.dart';

import 'fake_favorite_repository.dart';
import 'fake_gallery_repository.dart';

void main() {
  testWidgets('1425 逻辑宽度下搜索框紧跟导航，不贴到窗口右侧', (tester) async {
    tester.view.physicalSize = const Size(1425, 900);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          galleryRepositoryProvider.overrideWithValue(FakeGalleryRepository()),
          favoriteRepositoryProvider.overrideWithValue(
            FakeFavoriteRepository(),
          ),
        ],
        child: MaterialApp(
          theme: buildNexusTheme(NexusPalette.light),
          home: const GalleryPage(),
        ),
      ),
    );
    await tester.pumpAndSettle();

    final navRight = tester.getBottomRight(find.text('脚本工坊')).dx;
    final search = find.byKey(const ValueKey<String>('site-search'));
    final searchRect = tester.getRect(search);

    expect(searchRect.left, greaterThan(navRight));
    expect(searchRect.left, lessThan(1000));
    expect(searchRect.width, greaterThanOrEqualTo(200));
    expect(searchRect.right, lessThanOrEqualTo(1425));
    final settingsRect = tester.getRect(find.byIcon(Icons.settings_outlined));
    expect(settingsRect.left, greaterThan(searchRect.right));
    expect(settingsRect.right, lessThanOrEqualTo(1425));
    expect(tester.takeException(), isNull);
  });
}
