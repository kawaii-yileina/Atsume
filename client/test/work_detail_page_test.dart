import 'dart:ui' show PointerDeviceKind;

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nexus_desktop/design/theme.dart';
import 'package:nexus_desktop/design/tokens.dart';
import 'package:nexus_desktop/features/catalog/data/catalog_repository.dart';
import 'package:nexus_desktop/features/catalog/data/work_detail_cache.dart';
import 'package:nexus_desktop/features/catalog/model/work_models.dart';
import 'package:nexus_desktop/features/catalog/search_page.dart';
import 'package:nexus_desktop/features/catalog/work_detail_page.dart';
import 'package:nexus_desktop/features/shared/site_top_bar.dart';

import 'fake_catalog_repository.dart';

const List<int> _ratingCounts = <int>[
  79,
  35,
  50,
  138,
  365,
  1557,
  5872,
  12926,
  5690,
  2376,
];

AnimeMeta _meta({
  int bangumiId = 464376,
  List<String>? tags,
  List<AnimeTagStat>? tagStats,
}) {
  return AnimeMeta(
    bangumiId: bangumiId,
    name: '負けヒロインが多すぎる！',
    nameCn: '败犬女主太多了！',
    summary: '这是简介。' * 400,
    score: 8.0,
    rank: 266,
    votes: 29088,
    tags: tags ?? const <String>['恋爱', '校园'],
    tagStats:
        tagStats ??
        const <AnimeTagStat>[
          AnimeTagStat(name: '恋爱', count: 7996),
          AnimeTagStat(name: '校园', count: 7366),
        ],
    ratingCounts: _ratingCounts,
    airDate: '2024-07-13',
    totalEpisodes: 12,
  );
}

WorkDetail _detail({AnimeMeta? meta}) {
  final item = WorkItem(
    contentType: 'anime',
    title: '败犬女主太多了！',
    originalTitle: '負けヒロインが多すぎる！',
    year: 2024,
    totalUnits: 12,
    detailUrl: 'https://example.test/anime/464376',
    sourceName: '测试源',
  );
  return WorkDetail(
    summary: item,
    units: const <WorkUnit>[],
    resources: const <WorkResource>[],
    animeMeta: meta ?? _meta(),
  );
}

Future<void> _pumpDetail(
  WidgetTester tester,
  FakeCatalogRepository repository, {
  Size size = const Size(1600, 1100),
}) async {
  tester.view.physicalSize = size;
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);

  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        catalogRepositoryProvider.overrideWithValue(repository),
        workDetailCacheStoreProvider.overrideWithValue(_NoopDetailCache()),
      ],
      child: MaterialApp(
        theme: buildNexusTheme(NexusPalette.light),
        home: WorkDetailPage(item: repository.detail!.summary),
      ),
    ),
  );
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('小说详情把播放按钮换成目录，并能列出章节', (tester) async {
    tester.view.physicalSize = const Size(1600, 1000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    final item = WorkItem(
      contentType: 'novel',
      title: '测试小说',
      detailUrl: 'https://example.test/book/1',
      totalUnits: 2,
    );
    final detail = WorkDetail(
      summary: item,
      units: const <WorkUnit>[
        WorkUnit(
          type: 'CHAPTER',
          index: 1,
          title: '第一章 开端',
          url: 'https://example.test/book/1/1',
        ),
        WorkUnit(
          type: 'CHAPTER',
          index: 2,
          title: '第二章 转折',
          url: 'https://example.test/book/1/2',
        ),
      ],
      resources: const <WorkResource>[],
    );
    final repository = FakeCatalogRepository(detail: detail);

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
        catalogRepositoryProvider.overrideWithValue(repository),
        workDetailCacheStoreProvider.overrideWithValue(_NoopDetailCache()),
      ],
        child: MaterialApp(
          theme: buildNexusTheme(NexusPalette.light),
          home: WorkDetailPage(item: item),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('查看目录'), findsOneWidget);
    expect(find.text('开始播放'), findsNothing);
    expect(find.text('2 章'), findsOneWidget);

    await tester.tap(find.text('查看目录'));
    await tester.pumpAndSettle();

    expect(find.text('目录'), findsOneWidget);
    expect(find.text('第一章 开端'), findsOneWidget);
    expect(find.text('第二章 转折'), findsOneWidget);
    expect(find.textContaining('共 2 章'), findsOneWidget);
  });

  testWidgets('首屏展示评分分布、全部标签和三个页签', (tester) async {
    final tags = <AnimeTagStat>[
      for (var index = 1; index <= 30; index++)
        AnimeTagStat(name: '标签$index', count: 400 - index),
    ];
    final repository = FakeCatalogRepository(
      detail: _detail(meta: _meta(tagStats: tags)),
    );

    await _pumpDetail(tester, repository);

    expect(find.text('败犬女主太多了！'), findsOneWidget);
    expect(find.text('评分透视'), findsOneWidget);
    expect(find.byKey(const ValueKey<String>('rating-bar-8')), findsOneWidget);
    expect(find.text('概览'), findsOneWidget);
    expect(find.text('吐槽'), findsOneWidget);
    expect(find.text('角色'), findsOneWidget);

    // 标签不做折叠，第 30 个也要能直接找到
    expect(find.text('标签30'), findsOneWidget);
    expect(find.text('展开全部'), findsOneWidget);
  });

  testWidgets('窄窗口首屏改为纵向排列，不溢出', (tester) async {
    final repository = FakeCatalogRepository(detail: _detail());
    await _pumpDetail(tester, repository, size: const Size(760, 900));

    expect(find.text('败犬女主太多了！'), findsOneWidget);
    expect(find.text('评分透视'), findsOneWidget);
    expect(find.text('概览'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('悬停评分柱显示分数段人数和占比', (tester) async {
    final repository = FakeCatalogRepository(detail: _detail());
    await _pumpDetail(tester, repository);

    final gesture = await tester.createGesture(kind: PointerDeviceKind.mouse);
    await gesture.addPointer(location: Offset.zero);
    addTearDown(gesture.removePointer);
    await tester.pump();
    await gesture.moveTo(
      tester.getCenter(find.byKey(const ValueKey<String>('rating-bar-8'))),
    );
    await tester.pumpAndSettle();

    expect(find.text('8 分 · 1.3 万人 · 44.4%'), findsOneWidget);
  });

  testWidgets('点标签会切到搜索页，并按标签筛选番剧', (tester) async {
    final repository = FakeCatalogRepository(detail: _detail());
    tester.view.physicalSize = const Size(1600, 1100);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    SiteSection? navigated;
    final tagKey = const ValueKey<String>('detail-tag-恋爱');

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
        catalogRepositoryProvider.overrideWithValue(repository),
        workDetailCacheStoreProvider.overrideWithValue(_NoopDetailCache()),
      ],
        child: MaterialApp(
          theme: buildNexusTheme(NexusPalette.light),
          home: Consumer(
            builder: (context, ref, _) => Column(
              children: <Widget>[
                Text(ref.watch(catalogSearchRequestProvider)?.tag ?? ''),
                TextButton(
                  onPressed: () => Navigator.of(context).push<void>(
                    MaterialPageRoute<void>(
                      builder: (_) => WorkDetailPage(
                        item: repository.detail!.summary,
                        onNavigate: (section) => navigated = section,
                      ),
                    ),
                  ),
                  child: const Text('打开详情'),
                ),
              ],
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.text('打开详情'));
    await tester.pumpAndSettle();

    // 悬停时标签出现底色，离开后恢复透明。
    final gesture = await tester.createGesture(kind: PointerDeviceKind.mouse);
    await gesture.addPointer(location: Offset.zero);
    addTearDown(gesture.removePointer);
    await tester.pump();
    await gesture.moveTo(tester.getCenter(find.byKey(tagKey)));
    await tester.pumpAndSettle();
    final highlighted = tester.widget<AnimatedContainer>(
      find.descendant(
        of: find.byKey(tagKey),
        matching: find.byType(AnimatedContainer),
      ),
    );
    expect(
      (highlighted.decoration! as BoxDecoration).color,
      isNot(Colors.transparent),
    );
    await gesture.moveTo(Offset.zero);
    await tester.pumpAndSettle();

    await tester.tap(find.byKey(tagKey));
    await tester.pumpAndSettle();

    expect(navigated, SiteSection.catalog);
    expect(find.text('打开详情'), findsOneWidget);
    expect(find.text('恋爱'), findsOneWidget);
  });

  testWidgets('切到吐槽会加载第一页，长评可展开收起', (tester) async {
    final repository = FakeCatalogRepository(
      detail: _detail(),
      commentPage: AnimeCommentPage(
        total: 25,
        offset: 0,
        limit: 20,
        hasMore: false,
        items: <AnimeComment>[
          AnimeComment(
            id: 1,
            userName: '出生东西',
            content: List<String>.filled(80, '很长的吐槽。').join(),
            rate: 8,
            updatedAt: 1795300185,
          ),
          const AnimeComment(
            id: 2,
            userName: '另一个人',
            content: '还不错。',
            rate: 7,
            updatedAt: 1795278974,
          ),
        ],
      ),
    );
    await _pumpDetail(tester, repository);

    await tester.tap(find.byKey(const ValueKey<String>('detail-tab-comments')));
    await tester.pumpAndSettle();

    expect(repository.commentCalls, 1);
    expect(repository.lastCommentOffset, 0);
    expect(repository.lastCommentLimit, 20);
    expect(find.text('共 25 条'), findsOneWidget);
    expect(find.text('出生东西'), findsOneWidget);
    expect(find.textContaining('8 分'), findsOneWidget);
    expect(find.textContaining('2026-11'), findsWidgets);
    expect(find.text('展开全部'), findsOneWidget);

    await tester.tap(find.text('展开全部'));
    await tester.pumpAndSettle();
    expect(find.text('收起'), findsOneWidget);
  });

  testWidgets('切到角色会加载角色表并显示关系与声优', (tester) async {
    final repository = FakeCatalogRepository(
      detail: _detail(),
      characters: const <AnimeCharacter>[
        AnimeCharacter(
          id: 111328,
          name: '八奈見杏菜',
          relation: '主角',
          avatarUrl: '',
          actorName: '遠野ひかる',
        ),
      ],
    );
    await _pumpDetail(tester, repository);

    await tester.tap(
      find.byKey(const ValueKey<String>('detail-tab-characters')),
    );
    await tester.pumpAndSettle();

    expect(repository.characterCalls, 1);
    expect(find.text('八奈見杏菜'), findsOneWidget);
    expect(find.text('主角'), findsOneWidget);
    expect(find.text('CV 遠野ひかる'), findsOneWidget);
    expect(find.text('共 1 位'), findsOneWidget);
  });

  testWidgets('吐槽加载失败时给出原因和重试', (tester) async {
    final repository = FakeCatalogRepository(
      detail: _detail(),
      commentsError: const CatalogException('无法连接 Bangumi'),
    );
    await _pumpDetail(tester, repository);

    await tester.tap(find.byKey(const ValueKey<String>('detail-tab-comments')));
    await tester.pumpAndSettle();

    expect(find.text('吐槽没有加载出来'), findsOneWidget);
    expect(find.text('无法连接 Bangumi'), findsOneWidget);
    expect(find.text('重试'), findsOneWidget);
  });
}

/// 测试用空缓存：永远当作没有快照，避免读写真实数据目录。
class _NoopDetailCache extends WorkDetailCacheStore {
  _NoopDetailCache() : super(dataDir: '');

  @override
  Future<CachedWorkDetail?> load({
    required String url,
    required String title,
    WorkType type = WorkType.anime,
  }) async {
    return null;
  }

  @override
  Future<void> save({
    required String url,
    required String title,
    required WorkType type,
    required Map<String, dynamic> data,
  }) async {}
}
