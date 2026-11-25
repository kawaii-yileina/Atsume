import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nexus_desktop/core/settings/app_settings.dart';
import 'package:nexus_desktop/design/theme.dart';
import 'package:nexus_desktop/design/tokens.dart';
import 'package:nexus_desktop/features/catalog/data/catalog_repository.dart'
    show CatalogException;
import 'package:nexus_desktop/features/favorites/model/favorite_status.dart';
import 'package:nexus_desktop/features/mine/data/download_scanner.dart';
import 'package:nexus_desktop/features/mine/data/mine_repository.dart';
import 'package:nexus_desktop/features/mine/mine_page.dart';
import 'package:nexus_desktop/features/mine/model/content_category.dart';
import 'package:nexus_desktop/features/mine/model/mine_models.dart';

/// 固定返回下载条目的扫描器，避免 widget 测试依赖真实磁盘 IO。
class FakeDownloadScanner extends DownloadScanner {
  FakeDownloadScanner(this.entries);

  final List<DownloadFolderEntry> entries;

  @override
  Future<List<DownloadFolderEntry>> scan(String root) async => entries;
}

class FakeMineRepository implements MineRepository {
  FakeMineRepository({
    this.favorites = const <FavoriteEntry>[],
    this.progress = const <ProgressEntry>[],
    this.favoriteError,
  });

  List<FavoriteEntry> favorites;
  List<ProgressEntry> progress;
  Object? favoriteError;

  int favoriteCalls = 0;
  int deleteCalls = 0;
  FavoriteStatus? lastStatus;
  ContentCategory? lastCategory;
  ContentCategory? lastProgressCategory;

  bool _matchesCategory(String contentType, ContentCategory category) {
    final type = contentType.toLowerCase();
    return switch (category) {
      ContentCategory.all => true,
      ContentCategory.drama => type == 'drama',
      ContentCategory.anime => type == 'anime',
      ContentCategory.novel => type == 'novel',
      ContentCategory.comic => type == 'comic',
      ContentCategory.gallery => const <String>{
        'album',
        'illustration',
        'picture',
      }.contains(type),
      ContentCategory.other => !const <String>{
        'drama',
        'anime',
        'novel',
        'comic',
        'album',
        'illustration',
        'picture',
      }.contains(type),
    };
  }

  @override
  Future<FavoritePage> listFavorites({
    required FavoriteStatus status,
    ContentCategory category = ContentCategory.all,
    int current = 1,
    int pageSize = 24,
  }) async {
    favoriteCalls++;
    lastStatus = status;
    lastCategory = category;
    if (favoriteError != null) {
      throw favoriteError!;
    }
    final items = favorites
        .where(
          (item) =>
              item.status == status &&
              _matchesCategory(item.contentType, category),
        )
        .toList();
    return FavoritePage(
      items: items,
      total: items.length,
      current: current,
      pageSize: pageSize,
    );
  }

  @override
  Future<ProgressPage> listProgress({
    ContentCategory category = ContentCategory.all,
    int current = 1,
    int pageSize = 20,
  }) async {
    lastProgressCategory = category;
    final items = progress
        .where((item) => _matchesCategory(item.contentType, category))
        .toList();
    return ProgressPage(
      items: items,
      total: items.length,
      current: current,
      pageSize: pageSize,
    );
  }

  @override
  Future<void> deleteProgress(int id) async {
    deleteCalls++;
    progress = progress.where((item) => item.id != id).toList();
  }
}

Future<AppSettingsController> _settings(
  WidgetTester tester,
  String dataDir,
) async {
  // 不调用 load()：它会查询 Windows 系统代理并执行 Process.run，
  // widget 测试只需要一个可读写的下载目录，没必要碰系统网络设置。
  return AppSettingsController(dataDir: dataDir);
}

Future<void> _pumpPage(
  WidgetTester tester, {
  required FakeMineRepository repository,
  required AppSettingsController settings,
  DownloadScanner? scanner,
}) async {
  tester.view.physicalSize = const Size(1500, 1000);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);

  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        mineRepositoryProvider.overrideWithValue(repository),
        appSettingsProvider.overrideWith((ref) => settings),
      ],
      child: MaterialApp(
        theme: buildNexusTheme(NexusPalette.light),
        home: MinePage(onNavigate: (_) {}, scanner: scanner),
      ),
    ),
  );
  // 加载态有无限循环的进度圈，不能用 pumpAndSettle；假仓库同步返回，两帧即可。
  await tester.pump();
  await tester.pump(const Duration(milliseconds: 80));
}

/// 分区切换后等一帧加载完成，避开进度圈的无限动画。
Future<void> _settleLoad(WidgetTester tester) async {
  await tester.pump();
  await tester.pump(const Duration(milliseconds: 80));
}

void main() {
  testWidgets('收藏默认显示想看，切换分类会重新查询', (tester) async {
    final repository = FakeMineRepository(
      favorites: const <FavoriteEntry>[
        FavoriteEntry(
          id: 1,
          contentType: 'anime',
          source: 'age',
          contentKey: 'https://example.test/anime/1',
          title: '想看番剧',
          status: FavoriteStatus.wish,
        ),
        FavoriteEntry(
          id: 2,
          contentType: 'drama',
          source: 'ffzy',
          contentKey: 'https://example.test/drama/1',
          title: '在看看剧',
          status: FavoriteStatus.watching,
        ),
      ],
    );
    final settings = await _settings(tester, 'build/test-tmp/mine-a');

    await _pumpPage(tester, repository: repository, settings: settings);

    expect(find.text('收藏 · 想看'), findsOneWidget);
    expect(find.text('想看番剧'), findsOneWidget);
    expect(find.text('在看看剧'), findsNothing);

    await tester.tap(find.text('在看'));
    await _settleLoad(tester);

    expect(find.text('收藏 · 在看'), findsOneWidget);
    expect(find.text('在看看剧'), findsOneWidget);
    expect(find.text('想看番剧'), findsNothing);
    expect(repository.lastStatus, FavoriteStatus.watching);
    expect(repository.favoriteCalls, 2);
  });

  testWidgets('收藏可以按内容类型筛选', (tester) async {
    final repository = FakeMineRepository(
      favorites: const <FavoriteEntry>[
        FavoriteEntry(
          id: 1,
          contentType: 'anime',
          source: 'age',
          contentKey: 'https://example.test/anime/1',
          title: '想看番剧',
          status: FavoriteStatus.wish,
        ),
        FavoriteEntry(
          id: 2,
          contentType: 'drama',
          source: 'ffzy',
          contentKey: 'https://example.test/drama/1',
          title: '想看影视',
          status: FavoriteStatus.wish,
        ),
      ],
    );
    final settings = await _settings(tester, 'build/test-tmp/mine-filter-a');

    await _pumpPage(tester, repository: repository, settings: settings);

    expect(find.text('想看番剧'), findsOneWidget);
    expect(find.text('想看影视'), findsOneWidget);

    await tester.tap(find.text('全部类型'));
    await tester.pumpAndSettle();
    await tester.tap(find.widgetWithText(MenuItemButton, '影视'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 300));

    expect(repository.lastCategory, ContentCategory.drama);
    expect(find.text('想看影视'), findsOneWidget);
    expect(find.text('想看番剧'), findsNothing);
  });

  testWidgets('观看记录可以按内容类型筛选', (tester) async {
    final repository = FakeMineRepository(
      progress: const <ProgressEntry>[
        ProgressEntry(
          id: 7,
          contentType: 'anime',
          contentKey: 'https://example.test/anime/1',
          title: '测试番剧',
          unitIndex: 3,
        ),
        ProgressEntry(
          id: 8,
          contentType: 'drama',
          contentKey: 'https://example.test/drama/1',
          title: '测试影视',
          unitIndex: 2,
        ),
      ],
    );
    final settings = await _settings(tester, 'build/test-tmp/mine-filter-b');

    await _pumpPage(tester, repository: repository, settings: settings);
    await tester.tap(find.text('观看记录').first);
    await _settleLoad(tester);

    expect(find.text('测试番剧'), findsOneWidget);
    expect(find.text('测试影视'), findsOneWidget);

    await tester.tap(find.text('全部类型'));
    await tester.pumpAndSettle();
    await tester.tap(find.widgetWithText(MenuItemButton, '影视'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 300));

    expect(repository.lastProgressCategory, ContentCategory.drama);
    expect(find.text('测试影视'), findsOneWidget);
    expect(find.text('测试番剧'), findsNothing);
  });

  testWidgets('收藏为空时给出可执行的空状态', (tester) async {
    final repository = FakeMineRepository();
    final settings = await _settings(tester, 'build/test-tmp/mine-b');

    await _pumpPage(tester, repository: repository, settings: settings);

    expect(find.text('「想看」里还没有内容'), findsOneWidget);
    expect(find.text('去索引页'), findsOneWidget);
    expect(find.text('去图库'), findsOneWidget);
  });

  testWidgets('收藏读取失败展示原因和重试', (tester) async {
    final repository = FakeMineRepository(
      favoriteError: const CatalogException('收藏查询超时'),
    );
    final settings = await _settings(tester, 'build/test-tmp/mine-c');

    await _pumpPage(tester, repository: repository, settings: settings);

    expect(find.text('收藏查询超时'), findsOneWidget);
    expect(find.text('重试'), findsOneWidget);
  });

  testWidgets('观看记录可以删除，删除前会确认', (tester) async {
    final repository = FakeMineRepository(
      progress: const <ProgressEntry>[
        ProgressEntry(
          id: 7,
          contentType: 'anime',
          contentKey: 'https://example.test/anime/1',
          title: '测试番剧',
          unitIndex: 3,
          unitTitle: '第 3 集',
          positionSeconds: 600,
          durationSeconds: 1440,
        ),
      ],
    );
    final settings = await _settings(tester, 'build/test-tmp/mine-d');

    await _pumpPage(tester, repository: repository, settings: settings);
    await tester.tap(find.text('观看记录').first);
    await _settleLoad(tester);

    expect(find.text('测试番剧'), findsOneWidget);
    expect(find.textContaining('第 3 集'), findsOneWidget);
    expect(find.textContaining('看到 10:00'), findsOneWidget);

    await tester.tap(find.byTooltip('删除这条记录'));
    await tester.pumpAndSettle();
    expect(find.text('删除这条记录？'), findsOneWidget);

    await tester.tap(find.text('删除记录'));
    await tester.pumpAndSettle();

    expect(repository.deleteCalls, 1);
    expect(find.text('测试番剧'), findsNothing);
    expect(find.text('还没有观看记录'), findsOneWidget);
  });

  testWidgets('下载分区展示扫描到的文件夹与体积', (tester) async {
    final repository = FakeMineRepository();
    final settings = await _settings(tester, 'build/test-tmp/mine-e');
    final scanner = FakeDownloadScanner(<DownloadFolderEntry>[
      DownloadFolderEntry(
        path: 'D:/downloads/示例作品',
        name: '示例作品',
        fileCount: 2,
        totalBytes: 3072,
        modifiedAt: DateTime(2026, 11, 20, 18, 30),
      ),
    ]);

    await _pumpPage(
      tester,
      repository: repository,
      settings: settings,
      scanner: scanner,
    );
    await tester.tap(find.text('下载').first);
    await _settleLoad(tester);

    expect(find.text('示例作品'), findsOneWidget);
    expect(find.textContaining('2 个文件'), findsOneWidget);
    expect(find.textContaining('3 KB'), findsOneWidget);
  });
}
