import 'dart:async';

import 'package:flutter/gestures.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nexus_desktop/design/theme.dart';
import 'package:nexus_desktop/design/tokens.dart';
import 'package:nexus_desktop/features/discover/controller/discover_controller.dart';
import 'package:nexus_desktop/features/discover/data/discover_repository.dart';
import 'package:nexus_desktop/features/discover/discover_page.dart';
import 'package:nexus_desktop/features/discover/model/discover_models.dart';
import 'package:nexus_desktop/features/discover/widgets/discover_anime_card.dart';
import 'package:nexus_desktop/features/discover/widgets/discover_drama_card.dart';
import 'package:nexus_desktop/features/catalog/search_page.dart'
    show catalogSearchRequestProvider;
import 'package:nexus_desktop/features/mine/model/mine_models.dart';
import 'package:nexus_desktop/features/shared/site_top_bar.dart';

import 'fake_discover_repository.dart';

/// 发现页：默认停在今天、切换星期、两个页签、错误与空状态，以及本地快照首屏。
void main() {
  setUp(() {
    // 每个用例都从固定的视口开始，避免网格列数受上一个用例影响
  });

  DiscoverAnime anime(
    int id,
    String title, {
    double score = 8.0,
    int doing = 1200,
    int rated = 0,
    int totalEpisodes = 0,
    String airDate = '',
    List<String> genres = const <String>[],
    List<String> sources = const <String>[],
    List<String> regions = const <String>[],
  }) {
    return DiscoverAnime(
      bangumiId: id,
      title: title,
      coverUrl: '',
      score: score,
      doing: doing,
      rated: rated,
      airDate: airDate,
      totalEpisodes: totalEpisodes,
      genres: genres,
      sources: sources,
      regions: regions,
      detailUrl: 'https://bgm.tv/subject/$id',
    );
  }

  DiscoverDrama drama(
    int id,
    String title,
    String category, {
    String remarks = '',
    String year = '2026',
    String area = '大陆',
    String updatedAt = '2026-11-22 10:20:19',
  }) {
    return DiscoverDrama(
      vodId: id,
      title: title,
      coverUrl: '',
      category: category,
      typeName: category == 'movie' ? '动作片' : '国产剧',
      remarks: remarks,
      year: year,
      area: area,
      updatedAt: updatedAt,
      detailUrl:
          'https://cj.ffzyapi.com/api.php/provide/vod/?ac=detail&ids=$id',
    );
  }

  Future<void> pumpPage(
    WidgetTester tester,
    DiscoverFeed feed, {
    DiscoverDramaFeed dramaFeed = const DiscoverDramaFeed(),
    Object? dramaError,
    FakeDiscoverRepository? repository,
    DiscoverFeed? cached,
    DiscoverFeedSection? section = DiscoverFeedSection.today,
  }) async {
    tester.view.physicalSize = const Size(1440, 900);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    final fake = repository ??
        FakeDiscoverRepository(
          feed: feed,
          dramaFeed: dramaFeed,
          dramaError: dramaError,
        );
    fake.cachedAnime = cached;
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          if (section != null)
            discoverInitialSectionProvider.overrideWithValue(section),
          discoverRepositoryProvider.overrideWithValue(fake),
        ],
        child: MaterialApp(
          theme: buildNexusTheme(NexusPalette.light),
          home: const DiscoverPage(),
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  testWidgets('默认停在今天，卡片显示评分、在追人数和在看标记', (tester) async {
    final today = DateTime.now().weekday;
    await pumpPage(
      tester,
      DiscoverFeed(
        week: <DiscoverDay>[
          DiscoverDay(
            weekday: today,
            items: <DiscoverAnime>[anime(2, '普通番'), anime(1, '今天更新的番')],
          ),
        ],
        hot: <DiscoverAnime>[anime(1, '今天更新的番')],
        watchingKeys: <String>{'https://bgm.tv/subject/1'},
      ),
    );

    expect(find.text('今天更新的番'), findsWidgets);
    expect(find.text('8.0 分'), findsWidgets);
    expect(find.text('1200 人追'), findsWidgets);
    expect(find.byTooltip('收藏为「在看」'), findsWidgets);
    // 收藏为「在看」的番要置顶，而不只是加一个标记
    final titles = tester
        .widgetList<Text>(find.textContaining('番'))
        .map((text) => text.data)
        .toList();
    expect(titles.indexOf('今天更新的番'), lessThan(titles.indexOf('普通番')));
  });

  testWidgets('切换星期会换成那一天的内容', (tester) async {
    final today = DateTime.now().weekday;
    final other = today == 1 ? 2 : 1;
    final otherLabel = const <String>[
      '周一',
      '周二',
      '周三',
      '周四',
      '周五',
      '周六',
      '周日',
    ][other - 1];
    await pumpPage(
      tester,
      DiscoverFeed(
        week: <DiscoverDay>[
          DiscoverDay(weekday: today, items: <DiscoverAnime>[anime(1, '今天的番')]),
          DiscoverDay(
            weekday: other,
            items: <DiscoverAnime>[anime(2, '另一天的番')],
          ),
        ],
      ),
    );

    await tester.tap(find.text(otherLabel));
    await tester.pumpAndSettle();

    expect(find.text('另一天的番'), findsOneWidget);
    expect(find.text('今天的番'), findsNothing);
  });

  testWidgets('切到本季热门会显示榜单和排序说明', (tester) async {
    await pumpPage(
      tester,
      DiscoverFeed(
        week: <DiscoverDay>[
          DiscoverDay(
            weekday: DateTime.now().weekday,
            items: <DiscoverAnime>[anime(1, '放送表番剧')],
          ),
        ],
        hot: <DiscoverAnime>[anime(2, '热门番剧', score: 9.2, doing: 9000)],
      ),
    );

    await tester.tap(find.text('本季热门'));
    await tester.pumpAndSettle();

    expect(find.text('按评分与在追人数综合排序'), findsOneWidget);
    expect(find.text('热门番剧'), findsOneWidget);
    expect(find.text('放送表番剧'), findsNothing);
  });

  testWidgets('热门首屏 24 部，点显示更多后全部展开', (tester) async {
    final hot = <DiscoverAnime>[
      for (int i = 0; i < 30; i++) anime(i + 1, '热门番剧 $i'),
    ];
    await pumpPage(
      tester,
      DiscoverFeed(
        week: <DiscoverDay>[
          DiscoverDay(
            weekday: DateTime.now().weekday,
            items: const <DiscoverAnime>[],
          ),
        ],
        hot: hot,
      ),
    );

    await tester.tap(find.text('本季热门'));
    await tester.pumpAndSettle();
    expect(find.byType(DiscoverAnimeCard), findsNWidgets(24));
    expect(find.text('显示更多（还有 6 部）'), findsOneWidget);

    await tester.ensureVisible(find.text('显示更多（还有 6 部）'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('显示更多（还有 6 部）'));
    await tester.pumpAndSettle();
    expect(find.byType(DiscoverAnimeCard), findsNWidgets(30));
    expect(find.textContaining('显示更多'), findsNothing);
  });

  testWidgets('当天没有番剧时给出下一步', (tester) async {
    await pumpPage(
      tester,
      DiscoverFeed(
        week: <DiscoverDay>[
          DiscoverDay(
            weekday: DateTime.now().weekday,
            items: const <DiscoverAnime>[],
          ),
        ],
        hot: <DiscoverAnime>[anime(2, '热门番剧')],
      ),
    );

    expect(find.text('这一天没有放送的番剧'), findsOneWidget);
    await tester.tap(find.text('看本季热门'));
    await tester.pumpAndSettle();
    expect(find.text('热门番剧'), findsOneWidget);
  });

  testWidgets('连不上时显示旧数据、提示原因和重试', (tester) async {
    await pumpPage(
      tester,
      DiscoverFeed(
        stale: true,
        error: '无法连接 Bangumi，请检查网络或代理设置后重试。',
        week: <DiscoverDay>[
          DiscoverDay(
            weekday: DateTime.now().weekday,
            items: <DiscoverAnime>[anime(1, '缓存里的番')],
          ),
        ],
      ),
    );

    expect(find.text('缓存里的番'), findsOneWidget);
    expect(find.text('无法连接 Bangumi，请检查网络或代理设置后重试。'), findsOneWidget);
    expect(find.text('重试'), findsOneWidget);
  });

  testWidgets('悬停时卡片出现底色和描边', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: buildNexusTheme(NexusPalette.light),
        home: Scaffold(
          body: Center(
            child: SizedBox(
              width: 170,
              height: 380,
              child: DiscoverAnimeCard(anime: anime(1, '悬停测试'), onTap: () {}),
            ),
          ),
        ),
      ),
    );

    final gesture = await tester.createGesture(kind: PointerDeviceKind.mouse);
    await gesture.addPointer(location: Offset.zero);
    addTearDown(gesture.removePointer);
    await tester.pump();
    await gesture.moveTo(tester.getCenter(find.byType(DiscoverAnimeCard)));
    await tester.pump(const Duration(milliseconds: 200));

    final container = tester.widget<AnimatedContainer>(
      find
          .descendant(
            of: find.byType(DiscoverAnimeCard),
            matching: find.byType(AnimatedContainer),
          )
          .first,
    );
    final decoration = container.decoration! as BoxDecoration;
    expect(decoration.color, isNot(Colors.transparent));
    expect(decoration.border, isNotNull);
  });

  testWidgets('继续观看显示上次看到的集数和位置', (tester) async {
    await pumpPage(
      tester,
      DiscoverFeed(
        continueWatching: <ProgressEntry>[
          const ProgressEntry(
            id: 1,
            contentType: 'anime',
            contentKey: 'https://bgm.tv/subject/1',
            title: '追到一半的番',
            unitIndex: 8,
            positionSeconds: 754,
            durationSeconds: 1440,
          ),
        ],
        week: <DiscoverDay>[
          DiscoverDay(
            weekday: DateTime.now().weekday,
            items: <DiscoverAnime>[anime(1, '追到一半的番')],
          ),
        ],
      ),
    );

    expect(find.text('继续观看'), findsOneWidget);
    expect(find.text('追到一半的番'), findsWidgets);
    expect(find.text('第 8 集 · 看到 12:34 / 24:00'), findsOneWidget);
  });

  testWidgets('卡片显示总集数和最多两个标签', (tester) async {
    await pumpPage(
      tester,
      DiscoverFeed(
        week: <DiscoverDay>[
          DiscoverDay(
            weekday: DateTime.now().weekday,
            items: <DiscoverAnime>[
              anime(
                1,
                '带集数的番',
                totalEpisodes: 12,
                genres: <String>['奇幻', '战斗', '恋爱'],
                sources: <String>['漫画改'],
                regions: <String>['日本'],
              ),
            ],
          ),
        ],
      ),
    );

    expect(find.text('12 话 · 8.0 分'), findsOneWidget);
    expect(find.text('1200 人追'), findsOneWidget);
    expect(find.text('奇幻 · 战斗'), findsOneWidget);
    expect(find.textContaining('漫画改'), findsNothing);
  });

  testWidgets('筛选面板按三组显示数量，选中题材后只留对应番剧', (tester) async {
    final today = DateTime.now().weekday;
    await pumpPage(
      tester,
      DiscoverFeed(
        week: <DiscoverDay>[
          DiscoverDay(
            weekday: today,
            items: <DiscoverAnime>[
              anime(
                1,
                '奇幻番',
                genres: <String>['奇幻'],
                sources: <String>['漫画改'],
                regions: <String>['日本'],
              ),
              anime(
                2,
                '战斗番',
                genres: <String>['战斗'],
                sources: <String>['原创'],
                regions: <String>['日本'],
              ),
            ],
          ),
        ],
      ),
    );

    await tester.tap(find.text('筛选'));
    await tester.pumpAndSettle();
    expect(find.textContaining('同一组里可多选'), findsOneWidget);
    // 每个标签后面带当前候选里的作品数
    expect(find.text('2', findRichText: true), findsWidgets);

    await tester.tap(find.byKey(const ValueKey<String>('filter-genre-奇幻')));
    await tester.pumpAndSettle();

    expect(find.text('奇幻番'), findsOneWidget);
    expect(find.text('战斗番'), findsNothing);
    expect(find.text('筛选 · 1'), findsOneWidget);

    // 同组多选取并集：再加战斗，两部都回来
    await tester.tap(find.byKey(const ValueKey<String>('filter-genre-战斗')));
    await tester.pumpAndSettle();
    expect(find.text('奇幻番'), findsOneWidget);
    expect(find.text('战斗番'), findsOneWidget);

    // 不同组取交集：再加原创，只剩战斗番
    await tester.tap(find.byKey(const ValueKey<String>('filter-source-原创')));
    await tester.pumpAndSettle();
    expect(find.text('奇幻番'), findsNothing);
    expect(find.text('战斗番'), findsOneWidget);
  });

  testWidgets('筛选没有结果时说明原因，清除后恢复', (tester) async {
    await pumpPage(
      tester,
      DiscoverFeed(
        week: <DiscoverDay>[
          DiscoverDay(
            weekday: DateTime.now().weekday,
            items: <DiscoverAnime>[
              anime(1, '奇幻番', genres: <String>['奇幻'], sources: <String>['漫画改']),
              anime(2, '战斗番', genres: <String>['战斗'], sources: <String>['原创']),
            ],
          ),
        ],
      ),
    );

    await tester.tap(find.text('筛选'));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey<String>('filter-genre-奇幻')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey<String>('filter-source-原创')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('完成'));
    await tester.pumpAndSettle();

    expect(find.text('这一天没有符合筛选的番剧'), findsOneWidget);
    expect(find.text('这一周都没有符合这些条件的番。可以少选几个条件，或清除筛选。'), findsOneWidget);

    await tester.tap(find.text('清除筛选'));
    await tester.pumpAndSettle();
    expect(find.text('奇幻番'), findsOneWidget);
    expect(find.text('战斗番'), findsOneWidget);
    expect(find.text('筛选 · 1'), findsNothing);
  });

  testWidgets('筛选条件在切换星期和页签后保留', (tester) async {
    final today = DateTime.now().weekday;
    final other = today == 1 ? 2 : 1;
    final otherLabel = const <String>[
      '周一',
      '周二',
      '周三',
      '周四',
      '周五',
      '周六',
      '周日',
    ][other - 1];
    await pumpPage(
      tester,
      DiscoverFeed(
        week: <DiscoverDay>[
          DiscoverDay(
            weekday: today,
            items: <DiscoverAnime>[
              anime(1, '今天的奇幻番', genres: <String>['奇幻']),
            ],
          ),
          DiscoverDay(
            weekday: other,
            items: <DiscoverAnime>[
              anime(2, '另一天的奇幻番', genres: <String>['奇幻']),
              anime(3, '另一天的战斗番', genres: <String>['战斗']),
            ],
          ),
        ],
        hot: <DiscoverAnime>[
          anime(4, '热门奇幻番', genres: <String>['奇幻']),
          anime(5, '热门战斗番', genres: <String>['战斗']),
        ],
      ),
    );

    await tester.tap(find.text('筛选'));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey<String>('filter-genre-奇幻')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('完成'));
    await tester.pumpAndSettle();

    await tester.tap(find.text(otherLabel));
    await tester.pumpAndSettle();
    expect(find.text('另一天的奇幻番'), findsOneWidget);
    expect(find.text('另一天的战斗番'), findsNothing);

    await tester.tap(find.text('本季热门'));
    await tester.pumpAndSettle();
    expect(find.text('热门奇幻番'), findsOneWidget);
    expect(find.text('热门战斗番'), findsNothing);
  });

  testWidgets('改筛选后热门回到首批 24 部', (tester) async {
    final hot = <DiscoverAnime>[
      for (int i = 0; i < 30; i++)
        anime(i + 1, '奇幻番 $i', genres: <String>['奇幻']),
      for (int i = 0; i < 10; i++)
        anime(100 + i, '战斗番 $i', genres: <String>['战斗']),
    ];
    await pumpPage(
      tester,
      DiscoverFeed(
        week: <DiscoverDay>[
          DiscoverDay(
            weekday: DateTime.now().weekday,
            items: const <DiscoverAnime>[],
          ),
        ],
        hot: hot,
      ),
    );

    await tester.tap(find.text('本季热门'));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('显示更多（还有 16 部）'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('显示更多（还有 16 部）'));
    await tester.pumpAndSettle();
    expect(find.byType(DiscoverAnimeCard), findsNWidgets(40));

    await tester.ensureVisible(find.text('筛选'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('筛选'));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey<String>('filter-genre-奇幻')));
    await tester.pumpAndSettle();

    expect(find.byType(DiscoverAnimeCard), findsNWidgets(24));
    expect(find.text('显示更多（还有 6 部）'), findsOneWidget);
  });

  testWidgets('顶栏搜索会切到索引页并带上关键词', (tester) async {
    tester.view.physicalSize = const Size(1440, 900);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    SiteSection? target;
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          discoverRepositoryProvider.overrideWithValue(
            FakeDiscoverRepository(
              feed: DiscoverFeed(
                week: <DiscoverDay>[
                  DiscoverDay(
                    weekday: DateTime.now().weekday,
                    items: <DiscoverAnime>[anime(1, '某部番')],
                  ),
                ],
              ),
            ),
          ),
        ],
        child: MaterialApp(
          theme: buildNexusTheme(NexusPalette.light),
          home: DiscoverPage(
            onNavigate: (section) {
              target = section;
            },
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    final field = find.byType(TextField).first;
    await tester.enterText(field, '芙莉莲');
    await tester.testTextInput.receiveAction(TextInputAction.done);
    await tester.pumpAndSettle();

    expect(target, SiteSection.catalog);
    final container = ProviderScope.containerOf(
      tester.element(find.byType(DiscoverPage)),
    );
    expect(container.read(catalogSearchRequestProvider)?.keyword, '芙莉莲');
  });

  testWidgets('切到影视显示最近更新、分类和卡片信息', (tester) async {
    await pumpPage(
      tester,
      const DiscoverFeed(),
      dramaFeed: DiscoverDramaFeed(
        updatedAt: '2026-11-22T10:20:19',
        items: <DiscoverDrama>[
          drama(1, '刚上线的电影', 'movie', remarks: 'HD国语'),
          drama(2, '更新中的剧', 'series', remarks: '更新至第 12 集', area: '日本'),
        ],
      ),
    );

    await tester.tap(find.byKey(const ValueKey<String>('content-type-drama')));
    await tester.pumpAndSettle();

    expect(find.text('影视 · 最近上架的电影与剧集'), findsOneWidget);
    expect(find.text('按上架时间排序'), findsOneWidget);
    expect(find.text('刚上线的电影'), findsOneWidget);
    expect(find.text('更新中的剧'), findsOneWidget);
    expect(find.text('电影 · HD国语'), findsOneWidget);
    expect(find.text('剧集 · 更新至第 12 集'), findsOneWidget);
    expect(find.text('2026 · 日本'), findsOneWidget);
    expect(find.text('11-22'), findsNWidgets(2));
    // 影视区不提供题材筛选，避免放出没有数据的控件
    expect(find.text('筛选'), findsNothing);
  });

  testWidgets('影视分类只保留对应类型', (tester) async {
    await pumpPage(
      tester,
      const DiscoverFeed(),
      dramaFeed: DiscoverDramaFeed(
        items: <DiscoverDrama>[
          drama(1, '一部电影', 'movie'),
          drama(2, '一部连续剧', 'series'),
        ],
      ),
    );

    await tester.tap(find.byKey(const ValueKey<String>('content-type-drama')));
    await tester.pumpAndSettle();
    expect(find.byType(DiscoverDramaCard), findsNWidgets(2));

    await tester.tap(
      find.byKey(const ValueKey<String>('drama-category-movie')),
    );
    await tester.pumpAndSettle();
    expect(find.byType(DiscoverDramaCard), findsNWidgets(1));
    expect(find.text('一部电影'), findsOneWidget);
    expect(find.text('一部连续剧'), findsNothing);

    await tester.tap(
      find.byKey(const ValueKey<String>('drama-category-series')),
    );
    await tester.pumpAndSettle();
    expect(find.text('一部电影'), findsNothing);
    expect(find.text('一部连续剧'), findsOneWidget);
  });

  testWidgets('影视首屏 24 条，显示更多后继续展开', (tester) async {
    final items = <DiscoverDrama>[
      for (int i = 0; i < 30; i++) drama(i + 1, '电影 $i', 'movie'),
      for (int i = 0; i < 6; i++) drama(100 + i, '剧集 $i', 'series'),
    ];
    await pumpPage(
      tester,
      const DiscoverFeed(),
      dramaFeed: DiscoverDramaFeed(items: items),
    );

    await tester.tap(find.byKey(const ValueKey<String>('content-type-drama')));
    await tester.pumpAndSettle();
    expect(find.byType(DiscoverDramaCard), findsNWidgets(24));

    await tester.ensureVisible(find.text('显示更多（还有 12 部）'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('显示更多（还有 12 部）'));
    await tester.pumpAndSettle();
    expect(find.byType(DiscoverDramaCard), findsNWidgets(36));
  });

  testWidgets('影视加载失败时显示原因和重试', (tester) async {
    await pumpPage(
      tester,
      const DiscoverFeed(),
      dramaError: '无法连接非凡资源，请检查网络或代理设置后重试。',
    );

    await tester.tap(find.byKey(const ValueKey<String>('content-type-drama')));
    await tester.pumpAndSettle();

    expect(find.text('无法连接非凡资源，请检查网络或代理设置后重试。'), findsOneWidget);
    expect(find.text('重试'), findsOneWidget);
  });

  testWidgets('往季番剧默认加载上一年，卡片带年份', (tester) async {
    final lastYear = DateTime.now().year - 1;
    final repo = FakeDiscoverRepository(
      archiveFeed: DiscoverArchiveFeed(
        updatedAt: '2026-11-22T10:00:00',
        availableYears: <int>[lastYear, lastYear - 1],
        items: <DiscoverAnime>[
          anime(1, '去年的热门', airDate: '$lastYear-07-01', rated: 14000),
        ],
      ),
    );
    await pumpPage(tester, const DiscoverFeed(), repository: repo);

    await tester.tap(
      find.byKey(const ValueKey<String>('feed-section-archive')),
    );
    await tester.pumpAndSettle();

    expect(repo.archiveRequests, hasLength(1));
    expect(repo.archiveRequests.first, <int>{lastYear});
    expect(find.text('去年的热门'), findsOneWidget);
    expect(find.text('$lastYear · 8.0 分'), findsOneWidget);
    expect(find.text('1.4 万人评'), findsOneWidget);
    expect(find.text('按评分排序 · 已选 1 个年份'), findsOneWidget);
    // 只有默认年份时没有可清除的条件，不显示无作用的按钮
    expect(find.text('清除全部'), findsNothing);
  });

  testWidgets('往季年份组可以多选，选中后按所选年份重新请求', (tester) async {
    final lastYear = DateTime.now().year - 1;
    final repo = FakeDiscoverRepository(
      archiveFeed: DiscoverArchiveFeed(
        availableYears: <int>[lastYear, lastYear - 1],
        items: <DiscoverAnime>[
          anime(1, '去年的番', airDate: '$lastYear-07-01'),
          anime(2, '更早的番', airDate: '${lastYear - 1}-04-01'),
        ],
      ),
    );
    await pumpPage(tester, const DiscoverFeed(), repository: repo);
    await tester.tap(
      find.byKey(const ValueKey<String>('feed-section-archive')),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.text('筛选'));
    await tester.pumpAndSettle();
    expect(find.text('年份'), findsOneWidget);
    expect(
      find.byKey(ValueKey<String>('filter-year-${lastYear - 1}')),
      findsOneWidget,
    );

    await tester.tap(
      find.byKey(ValueKey<String>('filter-year-${lastYear - 1}')),
    );
    await tester.pumpAndSettle();

    expect(repo.archiveRequests.last, <int>{lastYear, lastYear - 1});
    expect(find.text('筛选 · 2'), findsOneWidget);
  });

  testWidgets('移除往季年份后提示选择年份，并可一键回到去年', (tester) async {
    final lastYear = DateTime.now().year - 1;
    final repo = FakeDiscoverRepository(
      archiveFeed: DiscoverArchiveFeed(
        availableYears: <int>[lastYear, lastYear - 1],
        items: <DiscoverAnime>[anime(1, '去年的番', airDate: '$lastYear-07-01')],
      ),
    );
    await pumpPage(tester, const DiscoverFeed(), repository: repo);
    await tester.tap(
      find.byKey(const ValueKey<String>('feed-section-archive')),
    );
    await tester.pumpAndSettle();

    final chip = find.byKey(ValueKey<String>('filter-selected-year-$lastYear'));
    await tester.tap(
      find.descendant(of: chip, matching: find.byIcon(Icons.close_rounded)),
    );
    await tester.pumpAndSettle();

    expect(find.text('还没有选择年份'), findsOneWidget);

    await tester.tap(find.text('看 $lastYear'));
    await tester.pumpAndSettle();
    expect(repo.archiveRequests.last, <int>{lastYear});
    expect(find.text('去年的番'), findsOneWidget);
  });

  testWidgets('往季加载失败时显示原因和重试', (tester) async {
    final repo = FakeDiscoverRepository(
      archiveError: '无法连接 Bangumi，请检查网络或代理设置后重试。',
    );
    await pumpPage(tester, const DiscoverFeed(), repository: repo);

    await tester.tap(
      find.byKey(const ValueKey<String>('feed-section-archive')),
    );
    await tester.pumpAndSettle();

    expect(find.text('往季番剧没有加载出来'), findsOneWidget);
    expect(find.text('无法连接 Bangumi，请检查网络或代理设置后重试。'), findsOneWidget);
    expect(find.text('重试'), findsOneWidget);
  });

  testWidgets('往季显示更多会请求下一页', (tester) async {
    final lastYear = DateTime.now().year - 1;
    final repo = FakeDiscoverRepository(
      archiveFeed: DiscoverArchiveFeed(
        pages: 2,
        hasMore: true,
        availableYears: <int>[lastYear],
        items: <DiscoverAnime>[anime(1, '去年的番', airDate: '$lastYear-07-01')],
      ),
    );
    await pumpPage(tester, const DiscoverFeed(), repository: repo);
    await tester.tap(
      find.byKey(const ValueKey<String>('feed-section-archive')),
    );
    await tester.pumpAndSettle();
    expect(repo.lastArchivePages, 0);

    await tester.ensureVisible(find.text('显示更多'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('显示更多'));
    await tester.pumpAndSettle();

    expect(repo.lastArchivePages, 3);
  });

  testWidgets('默认落在本季热门', (tester) async {
    await pumpPage(
      tester,
      DiscoverFeed(
        hot: <DiscoverAnime>[anime(1, '本季热门番')],
        updatedAt: '2026-11-24 12:00:00',
      ),
      section: null,
    );

    expect(find.text('本季热门番'), findsWidgets);
    expect(find.text('按评分与在追人数综合排序'), findsOneWidget);
  });

  testWidgets('有缓存时先显示榜单，后端更新后原地替换', (tester) async {
    final gate = Completer<DiscoverFeed>();
    final repository = FakeDiscoverRepository(animeCompleter: gate);

    await pumpPage(
      tester,
      const DiscoverFeed(),
      repository: repository,
      cached: DiscoverFeed(
        updatedAt: '2026-11-23 09:00:00',
        hot: <DiscoverAnime>[anime(7, '上次的榜单番')],
      ),
      section: DiscoverFeedSection.hot,
    );

    // 后端还没返回时，页面必须已经有内容，且不能出现首次加载提示。
    expect(find.text('上次的榜单番'), findsWidgets);
    expect(find.text('正在准备本季榜单'), findsNothing);
    expect(find.textContaining('数据更新于'), findsOneWidget);

    gate.complete(
      DiscoverFeed(
        hot: <DiscoverAnime>[anime(8, '这次的新榜单番')],
        updatedAt: '2026-11-24 12:00:00',
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('这次的新榜单番'), findsWidgets);
    expect(find.text('上次的榜单番'), findsNothing);
    expect(find.textContaining('数据更新于'), findsOneWidget);
  });

  testWidgets('缓存展示期间后台更新失败，保留榜单并给出可重试提示', (tester) async {
    await pumpPage(
      tester,
      const DiscoverFeed(),
      repository: FakeDiscoverRepository(animeError: Exception('网络不通')),
      cached: DiscoverFeed(
        updatedAt: '2026-11-23 09:00:00',
        hot: <DiscoverAnime>[anime(7, '离线也能看的番')],
      ),
      section: DiscoverFeedSection.hot,
    );

    expect(find.text('离线也能看的番'), findsWidgets);
    expect(find.text('暂时没能更新榜单，先显示上次的内容。'), findsOneWidget);
    expect(find.text('内容没有加载出来'), findsNothing);
  });

  testWidgets('放送表来自快照时先显示当天番剧，不出现“正在更新”提示', (tester) async {
    final gate = Completer<DiscoverFeed>();
    final today = DateTime.now().weekday;

    await pumpPage(
      tester,
      const DiscoverFeed(),
      repository: FakeDiscoverRepository(animeCompleter: gate),
      cached: DiscoverFeed(
        updatedAt: '2026-11-23 09:00:00',
        week: <DiscoverDay>[
          DiscoverDay(
            weekday: today,
            items: <DiscoverAnime>[anime(3, '快照里的今日番')],
          ),
        ],
        hot: <DiscoverAnime>[anime(3, '快照里的今日番')],
      ),
    );

    expect(find.text('快照里的今日番'), findsWidgets);
    expect(find.text('正在更新今日放送'), findsNothing);
  });

  testWidgets('影视页有快照时先显示上次的最近更新', (tester) async {
    final gate = Completer<DiscoverDramaFeed>();
    final repo = FakeDiscoverRepository(dramaCompleter: gate)
      ..cachedDrama = DiscoverDramaFeed(
        updatedAt: '2026-11-23T09:00:00',
        items: <DiscoverDrama>[drama(11, '上次的电影', 'movie')],
      );

    await pumpPage(tester, const DiscoverFeed(), repository: repo);
    await tester.tap(find.byKey(const ValueKey<String>('content-type-drama')));
    await tester.pumpAndSettle();

    expect(find.text('上次的电影'), findsOneWidget);
    expect(find.textContaining('没有加载出来'), findsNothing);
  });

  testWidgets('往季页有快照时先显示上次的年份结果', (tester) async {
    final lastYear = DateTime.now().year - 1;
    final gate = Completer<DiscoverArchiveFeed>();
    final repo = FakeDiscoverRepository(archiveCompleter: gate)
      ..cachedArchive = DiscoverArchiveFeed(
        updatedAt: '2026-11-23T09:00:00',
        items: <DiscoverAnime>[
          anime(12, '快照里的往季番', airDate: '$lastYear-04-01'),
        ],
      );

    await pumpPage(tester, const DiscoverFeed(), repository: repo);
    await tester.tap(
      find.byKey(const ValueKey<String>('feed-section-archive')),
    );
    await tester.pumpAndSettle();

    expect(find.text('快照里的往季番'), findsOneWidget);
  });

  testWidgets('没有缓存且后端还没返回时显示骨架和首次提示', (tester) async {
    final gate = Completer<DiscoverFeed>();
    final repository = FakeDiscoverRepository(animeCompleter: gate);

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          discoverInitialSectionProvider.overrideWithValue(
            DiscoverFeedSection.hot,
          ),
          discoverRepositoryProvider.overrideWithValue(repository),
        ],
        child: MaterialApp(
          theme: buildNexusTheme(NexusPalette.light),
          home: const DiscoverPage(),
        ),
      ),
    );
    await tester.pump();

    expect(find.text('正在准备本季榜单'), findsOneWidget);
    expect(find.textContaining('第一次启动需要多等一会儿'), findsOneWidget);

    gate.complete(
      DiscoverFeed(
        hot: <DiscoverAnime>[anime(8, '数据到了')],
        updatedAt: '2026-11-24 12:00:00',
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('数据到了'), findsWidgets);
  });
}
