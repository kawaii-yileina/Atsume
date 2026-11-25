import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/features/catalog/controller/catalog_search_controller.dart';
import 'package:nexus_desktop/features/catalog/data/catalog_repository.dart';
import 'package:nexus_desktop/features/catalog/model/work_models.dart';

import 'fake_catalog_repository.dart';

void main() {
  test('搜索成功进入 ready，并记录关键词与类型', () async {
    final repository = FakeCatalogRepository(
      items: <WorkItem>[sampleWork()],
      total: 1,
      hot: const <String>['芙莉莲'],
    );
    final controller = CatalogSearchController(repository: repository);

    await controller.search('芙莉莲');

    expect(controller.phase, SearchPhase.ready);
    expect(controller.items, hasLength(1));
    expect(repository.lastKeyword, '芙莉莲');
    expect(repository.lastType, WorkType.anime);
    controller.dispose();
  });

  test('空结果进入 empty', () async {
    final repository = FakeCatalogRepository();
    final controller = CatalogSearchController(repository: repository);

    await controller.search('没有这个作品');

    expect(controller.phase, SearchPhase.empty);
    expect(controller.items, isEmpty);
    controller.dispose();
  });

  test('搜索失败保留错误信息，可重试', () async {
    final repository = FakeCatalogRepository(
      searchError: const CatalogException('来源连接超时'),
    );
    final controller = CatalogSearchController(repository: repository);

    await controller.search('芙莉莲');
    expect(controller.phase, SearchPhase.failed);
    expect(controller.error, '来源连接超时');

    repository.searchError = null;
    repository.items = <WorkItem>[sampleWork()];
    await controller.retry();

    expect(controller.phase, SearchPhase.ready);
    expect(repository.searchCalls, 2);
    controller.dispose();
  });

  test('切换类型会重新加载来源，并带上当前筛选', () async {
    final repository = FakeCatalogRepository(
      items: <WorkItem>[sampleWork()],
      sources: const <CatalogSource>[
        CatalogSource(name: 'age', displayName: 'AGE动漫'),
      ],
    );
    final controller = CatalogSearchController(repository: repository);

    await controller.changeType(WorkType.drama);
    expect(controller.type, WorkType.drama);
    expect(controller.sources.single.name, 'age');

    await controller.search('测试');
    await controller.selectSource('age');
    expect(repository.lastSources, <String>{'age'});
    expect(repository.lastCurrent, 1);
    controller.dispose();
  });

  test('清空关键词回到 idle', () async {
    final repository = FakeCatalogRepository(items: <WorkItem>[sampleWork()]);
    final controller = CatalogSearchController(repository: repository);

    await controller.search('芙莉莲');
    controller.clear();

    expect(controller.phase, SearchPhase.idle);
    expect(controller.hasSearched, isFalse);
    controller.dispose();
  });

  test('tag: 前缀按标签筛选，不把标签当关键字', () async {
    final repository = FakeCatalogRepository(items: <WorkItem>[sampleWork()]);
    final controller = CatalogSearchController(repository: repository);

    await controller.search('tag:萝莉');

    expect(controller.tag, '萝莉');
    expect(controller.keyword, '');
    expect(controller.phase, SearchPhase.ready);
    expect(repository.lastKeyword, '');
    expect(repository.lastTagsInclude, <String>['萝莉']);
    controller.dispose();
  });

  test('普通关键词搜索不携带标签筛选', () async {
    final repository = FakeCatalogRepository(items: <WorkItem>[sampleWork()]);
    final controller = CatalogSearchController(repository: repository);

    await controller.searchByTag('萝莉');
    await controller.search('葬送的芙莉莲');

    expect(controller.tag, isNull);
    expect(controller.keyword, '葬送的芙莉莲');
    expect(repository.lastTagsInclude, isEmpty);
    controller.dispose();
  });

  test('标签模式下切换类型会清掉标签，避免其它类型误用番剧标签', () async {
    final repository = FakeCatalogRepository(items: <WorkItem>[sampleWork()]);
    final controller = CatalogSearchController(repository: repository);

    await controller.searchByTag('萝莉');
    await controller.changeType(WorkType.drama);

    expect(controller.tag, isNull);
    expect(controller.hasSearched, isFalse);
    expect(controller.phase, SearchPhase.idle);
    controller.dispose();
  });
}
