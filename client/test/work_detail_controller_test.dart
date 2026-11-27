import 'package:flutter_test/flutter_test.dart';
import 'package:atsume/features/catalog/controller/work_detail_controller.dart';
import 'package:atsume/features/catalog/data/catalog_repository.dart';
import 'package:atsume/features/catalog/data/work_detail_cache.dart';
import 'package:atsume/features/catalog/model/work_models.dart';

import 'fake_catalog_repository.dart';

void main() {
  test('详情加载成功，但不启动来源探测', () async {
    final repository = FakeCatalogRepository(detail: sampleDetail());
    final controller = WorkDetailController(
      repository: repository,
      item: sampleWork(),
    );

    await controller.load();

    expect(controller.phase, DetailPhase.ready);
    expect(controller.detail?.summary.title, '葬送的芙莉莲');
    expect(controller.probes, isEmpty);
    expect(controller.probing, isFalse);
    controller.dispose();
  });

  test('探测时带上当前作品的详情地址，标题搜不到也能探测', () async {
    final repository = FakeCatalogRepository(detail: sampleDetail());
    final controller = WorkDetailController(
      repository: repository,
      item: sampleWork(),
    );
    await controller.load();

    controller.startProbe();
    await Future<void>.delayed(Duration.zero);

    // 详情页来自具体来源时，探源必须直接使用该地址，而不是只靠标题重新搜索。
    expect(repository.lastProbeDetailUrl, 'https://example.test/detail/1');
    controller.dispose();
  });

  test('显式 startProbe 后才开始探测，并更新同一条来源', () async {
    final repository = FakeCatalogRepository(
      detail: sampleDetail(),
      probes: const <SourceProbe>[
        SourceProbe(
          stage: 'DISCOVERED',
          sourceName: 'AGE动漫',
          detailUrl: 'https://example.test/1',
        ),
        SourceProbe(
          stage: 'READY',
          sourceName: 'AGE动漫',
          detailUrl: 'https://example.test/1',
          available: true,
          latencyMs: 120,
          units: <WorkUnit>[
            WorkUnit(index: 1, title: '第 1 集', url: 'https://cdn.test/1.m3u8'),
          ],
        ),
      ],
    );
    final controller = WorkDetailController(
      repository: repository,
      item: sampleWork(),
    );
    await controller.load();

    controller.startProbe();
    await Future<void>.delayed(Duration.zero);
    await Future<void>.delayed(Duration.zero);

    expect(controller.probes, hasLength(1));
    expect(controller.probes.single.isReady, isTrue);
    expect(controller.probes.single.entryCount, 1);
    expect(controller.probeDone, isTrue);
    expect(controller.hasReadySource, isTrue);
    controller.dispose();
  });

  test('详情失败时保留验证信号，供页面展示“去验证”', () async {
    final repository = FakeCatalogRepository(
      detailError: const CatalogException(
        '该来源需要人机验证',
        code: CatalogException.verificationRequiredCode,
      ),
    );
    final controller = WorkDetailController(
      repository: repository,
      item: sampleWork(),
    );

    await controller.load();

    expect(controller.phase, DetailPhase.failed);
    expect(controller.errorRequiresVerification, isTrue);
    controller.dispose();
  });

  test('详情加载失败保留原因', () async {
    final repository = FakeCatalogRepository(
      detailError: const CatalogException('作品页打不开'),
    );
    final controller = WorkDetailController(
      repository: repository,
      item: sampleWork(),
    );

    await controller.load();

    expect(controller.phase, DetailPhase.failed);
    expect(controller.error, '作品页打不开');
    controller.dispose();
  });

  test('吐槽按页追加并用编号去重，角色成功加载后不再重复请求', () async {
    const meta = AnimeMeta(
      bangumiId: 464376,
      name: '負けヒロインが多すぎる！',
      nameCn: '败犬女主太多了！',
      summary: '',
      score: 8,
      rank: 266,
      votes: 29088,
      tags: <String>['恋爱'],
    );
    final repository = FakeCatalogRepository(
      detail: WorkDetail(
        summary: sampleWork(),
        units: const <WorkUnit>[],
        resources: const <WorkResource>[],
        animeMeta: meta,
      ),
      commentPages: const <AnimeCommentPage>[
        AnimeCommentPage(
          total: 3,
          offset: 0,
          limit: 20,
          hasMore: true,
          items: <AnimeComment>[
            AnimeComment(id: 1, userName: 'A', content: '一', rate: 8),
            AnimeComment(id: 2, userName: 'B', content: '二', rate: 7),
          ],
        ),
        AnimeCommentPage(
          total: 3,
          offset: 2,
          limit: 20,
          hasMore: false,
          // 第二页重复返回 id=2，验证不会出现两层同一条
          items: <AnimeComment>[
            AnimeComment(id: 2, userName: 'B', content: '二', rate: 7),
            AnimeComment(id: 3, userName: 'C', content: '三', rate: 9),
          ],
        ),
      ],
      characters: const <AnimeCharacter>[
        AnimeCharacter(
          id: 1,
          name: '八奈見杏菜',
          relation: '主角',
          avatarUrl: '',
          actorName: '遠野ひかる',
        ),
      ],
    );
    final controller = WorkDetailController(
      repository: repository,
      item: sampleWork(),
    );

    await controller.load();
    await controller.loadComments(reset: true);

    expect(repository.lastCommentOffset, 0);
    expect(controller.comments, hasLength(2));
    expect(controller.commentTotal, 3);
    expect(controller.commentsHasMore, isTrue);

    await controller.loadComments();

    expect(repository.lastCommentOffset, 20);
    expect(controller.comments, hasLength(3));
    expect(controller.commentsHasMore, isFalse);

    // 没有更多时再次滚动不会继续请求
    await controller.loadComments();
    expect(repository.commentCalls, 2);

    await controller.loadCharacters();
    await controller.loadCharacters();
    expect(repository.characterCalls, 1);
    expect(controller.characters.single.name, '八奈見杏菜');
    controller.dispose();
  });

  test('有快照时先出内容，后端更新失败保留快照并提示', () async {
    final cache = _MemoryDetailCache(
      cached: CachedWorkDetail(
        data: _cachedDetailJson(),
        savedAt: DateTime.now(),
      ),
    );
    final repository = FakeCatalogRepository(
      detailError: const CatalogException('网络不通'),
    );
    final controller = WorkDetailController(
      repository: repository,
      item: sampleWork(),
      cache: cache,
    );

    await controller.load();

    expect(controller.phase, DetailPhase.ready);
    expect(controller.detail?.summary.title, '缓存里的番剧');
    expect(controller.showingCachedDetail, isTrue);
    expect(controller.detailUpdateError, '网络不通');
    controller.dispose();
  });

  test('快照先出内容，后端成功后原地替换并清掉缓存标记', () async {
    final cache = _MemoryDetailCache(
      cached: CachedWorkDetail(
        data: _cachedDetailJson(),
        savedAt: DateTime.now(),
      ),
    );
    final controller = WorkDetailController(
      repository: FakeCatalogRepository(detail: sampleDetail()),
      item: sampleWork(),
      cache: cache,
    );

    await controller.load();

    expect(controller.phase, DetailPhase.ready);
    expect(controller.detail?.summary.title, '葬送的芙莉莲');
    expect(controller.showingCachedDetail, isFalse);
    expect(controller.detailUpdateError, isNull);
    controller.dispose();
  });
}

/// 测试用详情快照：只含界面需要的字段，够 `WorkDetail.fromJson` 解析。
Map<String, dynamic> _cachedDetailJson() {
  return <String, dynamic>{
    'summary': <String, dynamic>{
      'title': '缓存里的番剧',
      'detailUrl': 'https://example.test/cached',
    },
    'units': <Map<String, dynamic>>[
      <String, dynamic>{'index': 1, 'title': '第 1 集'},
    ],
    'resources': <Map<String, dynamic>>[],
  };
}

/// 内存版详情缓存，避免测试读写真实数据目录。
class _MemoryDetailCache extends WorkDetailCacheStore {
  _MemoryDetailCache({this.cached}) : super(dataDir: '');

  CachedWorkDetail? cached;

  Map<String, dynamic>? saved;

  @override
  Future<CachedWorkDetail?> load({
    required String url,
    required String title,
    WorkType type = WorkType.anime,
  }) async {
    return cached;
  }

  @override
  Future<void> save({
    required String url,
    required String title,
    required WorkType type,
    required Map<String, dynamic> data,
  }) async {
    saved = data;
  }
}
