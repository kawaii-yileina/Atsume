import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:atsume/design/theme.dart';
import 'package:atsume/design/tokens.dart';
import 'package:atsume/features/catalog/data/catalog_repository.dart'
    show CatalogException;
import 'package:atsume/features/catalog/model/work_models.dart'
    show SearchSourceHealth;
import 'package:atsume/features/favorites/data/favorite_repository.dart';
import 'package:atsume/features/gallery/data/gallery_repository.dart';
import 'package:atsume/features/gallery/gallery_page.dart';
import 'package:atsume/features/gallery/model/gallery_models.dart';
import 'package:atsume/features/shared/site_top_bar.dart';

import 'fake_favorite_repository.dart';
import 'fake_gallery_repository.dart';

Future<void> _pumpPage(
  WidgetTester tester,
  FakeGalleryRepository repository, {
  ValueChanged<SiteSection>? onNavigate,
  Size size = const Size(1600, 1000),
  FakeFavoriteRepository? favorites,
}) async {
  tester.view.physicalSize = size;
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);

  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        galleryRepositoryProvider.overrideWithValue(repository),
        favoriteRepositoryProvider.overrideWithValue(
          favorites ?? FakeFavoriteRepository(),
        ),
      ],
      child: MaterialApp(
        theme: buildAtsumeTheme(AtsumePalette.light),
        home: GalleryPage(onNavigate: onNavigate),
      ),
    ),
  );
  await tester.pumpAndSettle();
}

Future<void> _search(WidgetTester tester, String keyword) async {
  await tester.enterText(find.byType(TextField), keyword);
  await tester.testTextInput.receiveAction(TextInputAction.done);
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('空闲态展示图库说明与热门词', (tester) async {
    final repository = FakeGalleryRepository(hot: const <String>['初音']);
    await _pumpPage(tester, repository);

    expect(find.text('输入关键词开始浏览'), findsOneWidget);
    expect(find.text('初音'), findsOneWidget);
  });

  testWidgets('搜索后展示图集，点击进入详情', (tester) async {
    final repository = FakeGalleryRepository(
      items: <GalleryEntry>[sampleGalleryEntry()],
      total: 1,
      detail: sampleGalleryDetail(),
    );
    await _pumpPage(tester, repository);

    await _search(tester, '芙莉莲');

    expect(find.text('示例图集'), findsOneWidget);
    expect(find.textContaining('测试图库'), findsAtLeastNWidgets(1));

    await tester.tap(find.text('示例图集'));
    await tester.pumpAndSettle();

    expect(find.text('复制原页地址'), findsWidgets);
    expect(repository.lastDetailUrl, 'https://example.test/gallery/1');
  });

  testWidgets('空结果显示说明，不发假数据', (tester) async {
    await _pumpPage(tester, FakeGalleryRepository());

    await _search(tester, '没有这个图集');

    expect(find.textContaining('没有找到'), findsOneWidget);
    expect(find.text('换关键词'), findsOneWidget);
  });

  testWidgets('搜索失败展示错误与重试', (tester) async {
    final repository = FakeGalleryRepository(
      searchError: const CatalogException('图库来源连接超时'),
    );
    await _pumpPage(tester, repository);

    await _search(tester, '芙莉莲');

    expect(find.text('图库来源连接超时'), findsOneWidget);
    expect(find.text('重试'), findsOneWidget);
  });

  testWidgets('图库来源失败时提示来源和原因，不只显示空结果', (tester) async {
    final repository = FakeGalleryRepository(
      sourceWarnings: const <SearchSourceHealth>[
        SearchSourceHealth(
          name: 'test',
          displayName: '测试图库',
          status: 'WATCH',
          lastFailureReason: '站点限流',
        ),
      ],
    );
    await _pumpPage(tester, repository);

    await _search(tester, 'cosplay');

    expect(find.textContaining('没有找到'), findsOneWidget);
    expect(find.text('部分来源最近请求失败'), findsOneWidget);
    expect(find.textContaining('测试图库 · 最近失败：站点限流'), findsOneWidget);
  });

  testWidgets('来源列表读取失败时显示原因与重试，而不是“没有配置来源”', (tester) async {
    final repository = FakeGalleryRepository(
      sourcesError: const CatalogException('来源接口超时'),
    );
    await _pumpPage(tester, repository);

    expect(find.text('来源接口超时'), findsOneWidget);
    expect(find.text('重试读取来源'), findsOneWidget);
    expect(find.text('还没有配置图库来源'), findsNothing);
  });

  testWidgets('来源失败但搜索成功时，仍然展示结果', (tester) async {
    final repository = FakeGalleryRepository(
      items: <GalleryEntry>[sampleGalleryEntry()],
      total: 1,
      sourcesError: const CatalogException('来源接口超时'),
    );
    await _pumpPage(tester, repository);

    await _search(tester, 'cosplay');

    expect(find.text('示例图集'), findsOneWidget);
    expect(find.text('来源接口超时'), findsNothing);
  });

  testWidgets('960 逻辑宽度与长标题下不溢出', (tester) async {
    final repository = FakeGalleryRepository(
      items: <GalleryEntry>[
        for (var i = 0; i < 8; i++)
          sampleGalleryEntry(title: '这是一个非常长的图集标题，用来确认两行标题不会把网格撑破 $i'),
      ],
      total: 8,
    );
    await _pumpPage(tester, repository, size: const Size(960, 600));

    await _search(tester, 'cosplay');

    expect(find.textContaining('非常长的图集标题'), findsWidgets);
    expect(tester.takeException(), isNull);
  });

  testWidgets('单图没有可用地址时给出提示，不静默无反应', (tester) async {
    final repository = FakeGalleryRepository(
      items: <GalleryEntry>[
        const GalleryEntry(
          kind: 'image',
          title: '只有缩略图的条目',
          url: '',
          galleryUrl: '',
        ),
      ],
      total: 1,
    );
    await _pumpPage(tester, repository);

    await _search(tester, 'cosplay');
    await tester.tap(find.text('只有缩略图的条目'));
    await tester.pumpAndSettle();

    expect(find.text('这条内容没有可用地址，可能只有缩略图。'), findsOneWidget);
  });

  testWidgets('收藏按钮展开状态菜单，选择想看后写入后端', (tester) async {
    final favorites = FakeFavoriteRepository();
    final repository = FakeGalleryRepository(
      items: <GalleryEntry>[sampleGalleryEntry()],
      total: 1,
    );
    await _pumpPage(tester, repository, favorites: favorites);

    await _search(tester, 'cosplay');
    await tester.tap(find.byIcon(Icons.bookmark_border).first);
    await tester.pumpAndSettle();

    expect(find.text('想看'), findsOneWidget);
    expect(find.text('在看'), findsOneWidget);
    expect(find.text('看过'), findsOneWidget);

    await tester.tap(find.text('想看'));
    await tester.pumpAndSettle();

    expect(favorites.collectCalls, 1);
    expect(favorites.lastContentType, 'album');
    expect(favorites.lastContentKey, 'https://example.test/gallery/1');
    expect(find.text('已加入「想看」'), findsOneWidget);
    expect(find.byIcon(Icons.bookmark), findsOneWidget);
  });

  testWidgets('搜索回填的 favoritedKeys 直接显示为已收藏', (tester) async {
    final repository = FakeGalleryRepository(
      items: <GalleryEntry>[sampleGalleryEntry()],
      total: 1,
      favoritedKeys: const <String>{'album:https://example.test/gallery/1'},
    );
    await _pumpPage(tester, repository);

    await _search(tester, 'cosplay');

    expect(find.byIcon(Icons.bookmark), findsOneWidget);
    expect(find.byIcon(Icons.bookmark_border), findsNothing);
  });

  testWidgets('已收藏时菜单可以取消收藏', (tester) async {
    final favorites = FakeFavoriteRepository();
    final repository = FakeGalleryRepository(
      items: <GalleryEntry>[sampleGalleryEntry()],
      total: 1,
    );
    await _pumpPage(tester, repository, favorites: favorites);

    await _search(tester, 'cosplay');
    await tester.tap(find.byIcon(Icons.bookmark_border).first);
    await tester.pumpAndSettle();
    await tester.tap(find.text('想看'));
    await tester.pumpAndSettle();
    expect(find.byIcon(Icons.bookmark), findsOneWidget);
    // 等第一条提示自动消失，否则第二条会排在队列里，测不到取消提示。
    await tester.pump(const Duration(seconds: 4));
    await tester.pumpAndSettle();

    await tester.tap(find.byIcon(Icons.bookmark).first);
    await tester.pumpAndSettle();
    await tester.tap(find.text('取消收藏'));
    await tester.pumpAndSettle();

    expect(favorites.removeCalls, 1);
    expect(find.text('已取消收藏'), findsOneWidget);
    expect(find.byIcon(Icons.bookmark_border), findsOneWidget);
  });

  testWidgets('收藏失败显示原因，不假装成功', (tester) async {
    final favorites = FakeFavoriteRepository(
      collectError: const CatalogException('收藏接口超时'),
    );
    final repository = FakeGalleryRepository(
      items: <GalleryEntry>[sampleGalleryEntry()],
      total: 1,
    );
    await _pumpPage(tester, repository, favorites: favorites);

    await _search(tester, 'cosplay');
    await tester.tap(find.byIcon(Icons.bookmark_border).first);
    await tester.pumpAndSettle();
    await tester.tap(find.text('想看'));
    await tester.pumpAndSettle();

    expect(find.text('收藏失败：收藏接口超时'), findsOneWidget);
    expect(find.byIcon(Icons.bookmark_border), findsOneWidget);
  });

  testWidgets('详情页收藏后返回网格，标记同步为已收藏', (tester) async {
    final repository = FakeGalleryRepository(
      items: <GalleryEntry>[sampleGalleryEntry()],
      total: 1,
      detail: sampleGalleryDetail(),
    );
    await _pumpPage(tester, repository);

    await _search(tester, 'cosplay');
    await tester.tap(find.text('示例图集'));
    await tester.pumpAndSettle();

    await tester.tap(find.byIcon(Icons.bookmark_border).first);
    await tester.pumpAndSettle();
    await tester.tap(find.text('想看'));
    await tester.pumpAndSettle();
    expect(find.text('已加入「想看」'), findsOneWidget);

    await tester.tap(find.byIcon(Icons.arrow_back).first);
    await tester.pumpAndSettle();

    expect(find.byIcon(Icons.bookmark), findsOneWidget);
    expect(find.byIcon(Icons.bookmark_border), findsNothing);
  });

  testWidgets('顶栏点击索引会发出导航事件', (tester) async {
    SiteSection? navigated;
    await _pumpPage(
      tester,
      FakeGalleryRepository(),
      onNavigate: (section) => navigated = section,
    );

    await tester.tap(find.text('搜索'));
    await tester.pumpAndSettle();

    expect(navigated, SiteSection.catalog);
  });

  testWidgets('八条结果按网格排布，不出现溢出', (tester) async {
    final repository = FakeGalleryRepository(
      items: <GalleryEntry>[
        for (var i = 0; i < 8; i++) sampleGalleryEntry(title: '图集 $i'),
      ],
      total: 8,
    );
    await _pumpPage(tester, repository);

    await _search(tester, 'cosplay');

    expect(find.text('图集 0'), findsOneWidget);
    expect(find.text('图集 7'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
