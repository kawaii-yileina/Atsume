import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:atsume/design/theme.dart';
import 'package:atsume/design/tokens.dart';
import 'package:atsume/features/catalog/data/catalog_repository.dart';
import 'package:atsume/features/catalog/model/work_models.dart';
import 'package:atsume/features/catalog/search_page.dart';
import 'package:atsume/features/catalog/widgets/catalog_result_row.dart';

import 'fake_catalog_repository.dart';

Future<void> _pumpPage(
  WidgetTester tester,
  FakeCatalogRepository repository,
) async {
  tester.view.physicalSize = const Size(1600, 1000);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);

  await tester.pumpWidget(
    ProviderScope(
      overrides: [catalogRepositoryProvider.overrideWithValue(repository)],
      child: MaterialApp(
        theme: buildAtsumeTheme(AtsumePalette.light),
        home: const CatalogSearchPage(),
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
  testWidgets('空闲态展示搜索提示与热门词', (tester) async {
    final repository = FakeCatalogRepository(hot: const <String>['芙莉莲']);
    await _pumpPage(tester, repository);

    expect(find.text('输入关键词开始检索'), findsOneWidget);
    expect(find.text('芙莉莲'), findsOneWidget);
  });

  testWidgets('搜索后展示结果格，点击进入详情', (tester) async {
    final item = sampleWork();
    final repository = FakeCatalogRepository(
      items: <WorkItem>[item],
      total: 1,
      detail: WorkDetail(
        summary: item,
        units: const <WorkUnit>[],
        resources: const <WorkResource>[],
      ),
    );
    await _pumpPage(tester, repository);

    await _search(tester, '芙莉莲');

    expect(find.text('葬送的芙莉莲'), findsOneWidget);

    await tester.tap(find.text('葬送的芙莉莲'));
    await tester.pumpAndSettle();

    expect(find.text('作品详情'), findsOneWidget);
    expect(find.text('开始播放'), findsOneWidget);
  });

  testWidgets('tag: 输入按标签筛选并显示标签标题和可移除标签', (tester) async {
    final repository = FakeCatalogRepository(
      items: <WorkItem>[sampleWork()],
      total: 1,
    );
    await _pumpPage(tester, repository);

    await _search(tester, 'tag:萝莉');

    expect(find.text('标签「萝莉」的番剧'), findsOneWidget);
    expect(repository.lastKeyword, '');
    expect(repository.lastTagsInclude, <String>['萝莉']);
    expect(find.text('标签'), findsOneWidget);

    await tester.tap(find.byIcon(Icons.close));
    await tester.pumpAndSettle();

    expect(find.text('输入关键词开始检索'), findsOneWidget);
    expect(find.text('标签「萝莉」的番剧'), findsNothing);
  });

  testWidgets('宽屏下结果按海报网格排布，封面有足够面积', (tester) async {
    final items = <WorkItem>[
      for (var i = 0; i < 7; i++)
        WorkItem(
          contentType: 'anime',
          title: '作品 $i',
          detailUrl: 'https://example.test/$i',
          sourceName: 'Bangumi',
        ),
    ];
    await _pumpPage(
      tester,
      FakeCatalogRepository(items: items, total: items.length),
    );

    await _search(tester, '作品');

    final firstY = tester.getTopLeft(find.text('作品 0')).dy;
    final secondY = tester.getTopLeft(find.text('作品 1')).dy;
    final sixthY = tester.getTopLeft(find.text('作品 5')).dy;
    final seventhY = tester.getTopLeft(find.text('作品 6')).dy;
    expect(secondY, firstY);
    expect(sixthY, firstY);
    expect(seventhY, greaterThan(firstY));

    final tileWidth = tester.getSize(find.byType(CatalogResultRow).first).width;
    expect(tileWidth, greaterThan(150));
  });

  testWidgets('空结果显示说明，不发假数据', (tester) async {
    await _pumpPage(tester, FakeCatalogRepository());

    await _search(tester, '没有这个作品');

    expect(find.textContaining('没有找到'), findsOneWidget);
    expect(find.text('换关键词'), findsOneWidget);
  });

  testWidgets('搜索失败展示错误与重试', (tester) async {
    final repository = FakeCatalogRepository(
      searchError: const CatalogException('来源连接超时'),
    );
    await _pumpPage(tester, repository);

    await _search(tester, '芙莉莲');

    expect(find.text('来源连接超时'), findsOneWidget);
    expect(find.text('重试'), findsOneWidget);
  });

  testWidgets('部分来源失败时提示来源和原因，不静默减少结果', (tester) async {
    final repository = FakeCatalogRepository(
      sources: const <CatalogSource>[
        CatalogSource(name: 'drama-a', displayName: '甲来源'),
      ],
      items: <WorkItem>[
        const WorkItem(
          contentType: 'drama',
          title: '测试剧集',
          detailUrl: 'https://example.test/drama/1',
          sourceName: '甲来源',
        ),
      ],
      total: 1,
      sourceWarnings: const <SearchSourceHealth>[
        SearchSourceHealth(
          name: 'drama-b',
          displayName: '乙来源',
          status: 'WATCH',
          lastFailureReason: '连接超时',
        ),
      ],
    );
    await _pumpPage(tester, repository);

    await tester.tap(find.text('影视'));
    await tester.pumpAndSettle();
    await _search(tester, '测试');

    expect(find.text('部分来源最近请求失败'), findsOneWidget);
    expect(find.textContaining('乙来源 · 最近失败：连接超时'), findsOneWidget);
    expect(find.text('测试剧集'), findsOneWidget);
  });

  testWidgets('空结果且来源失败时同时说明没有结果和失败原因', (tester) async {
    final repository = FakeCatalogRepository(
      sources: const <CatalogSource>[
        CatalogSource(name: 'drama-a', displayName: '甲来源'),
      ],
      sourceWarnings: const <SearchSourceHealth>[
        SearchSourceHealth(
          name: 'drama-a',
          displayName: '甲来源',
          status: 'DEGRADED',
          lastFailureReason: '站点返回 503',
        ),
      ],
    );
    await _pumpPage(tester, repository);

    await tester.tap(find.text('影视'));
    await tester.pumpAndSettle();
    await _search(tester, '没有这个作品');

    expect(find.textContaining('没有找到'), findsOneWidget);
    expect(find.text('部分来源最近请求失败'), findsOneWidget);
    expect(find.textContaining('甲来源 · 连续失败：站点返回 503'), findsOneWidget);
  });

  testWidgets('没有来源的类型给出明确说明', (tester) async {
    final repository = FakeCatalogRepository();
    await _pumpPage(tester, repository);

    await tester.tap(find.text('影视'));
    await tester.pumpAndSettle();

    expect(find.text('影视还没有配置来源'), findsOneWidget);
    expect(find.text('去搜番剧'), findsOneWidget);
  });
}
