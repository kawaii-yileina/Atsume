import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/features/catalog/data/catalog_repository.dart'
    show CatalogException;
import 'package:nexus_desktop/features/catalog/model/work_models.dart'
    show CatalogSource;
import 'package:nexus_desktop/features/gallery/controller/gallery_search_controller.dart';
import 'package:nexus_desktop/features/gallery/model/gallery_models.dart';

import 'fake_gallery_repository.dart';

void main() {
  test('搜索成功进入 ready，并记录类型、关键词与分页', () async {
    final repository = FakeGalleryRepository(
      items: <GalleryEntry>[sampleGalleryEntry()],
      total: 1,
    );
    final controller = GallerySearchController(repository: repository);

    await controller.search('芙莉莲');

    expect(controller.phase, GalleryPhase.ready);
    expect(controller.items, hasLength(1));
    expect(repository.lastKeyword, '芙莉莲');
    expect(repository.lastType, GalleryType.album);
    expect(repository.lastCurrent, 1);
    expect(repository.lastPageSize, 20);
    controller.dispose();
  });

  test('空结果进入 empty', () async {
    final controller = GallerySearchController(
      repository: FakeGalleryRepository(),
    );

    await controller.search('没有这个图集');

    expect(controller.phase, GalleryPhase.empty);
    expect(controller.items, isEmpty);
    controller.dispose();
  });

  test('搜索失败保留错误信息，重试后恢复', () async {
    final repository = FakeGalleryRepository(
      searchError: const CatalogException('图库来源连接超时'),
    );
    final controller = GallerySearchController(repository: repository);

    await controller.search('芙莉莲');
    expect(controller.phase, GalleryPhase.failed);
    expect(controller.error, '图库来源连接超时');

    repository.searchError = null;
    repository.items = <GalleryEntry>[sampleGalleryEntry()];
    await controller.retry();

    expect(controller.phase, GalleryPhase.ready);
    expect(repository.searchCalls, 2);
    controller.dispose();
  });

  test('切换类型会重新加载来源，并把来源筛选带进请求', () async {
    final repository = FakeGalleryRepository(
      items: <GalleryEntry>[sampleGalleryEntry()],
      sources: const <CatalogSource>[
        CatalogSource(name: 'pixiv', displayName: 'Pixiv 插画'),
      ],
    );
    final controller = GallerySearchController(repository: repository);

    await controller.changeType(GalleryType.illustration);
    expect(controller.type, GalleryType.illustration);

    await controller.search('初音');
    await controller.selectSource('pixiv');

    expect(repository.lastType, GalleryType.illustration);
    expect(repository.lastSources, <String>{'pixiv'});
    controller.dispose();
  });

  test('分页使用当前页与固定页大小', () async {
    final repository = FakeGalleryRepository(
      items: <GalleryEntry>[sampleGalleryEntry()],
      total: 100,
    );
    final controller = GallerySearchController(repository: repository);

    await controller.search('测试');
    await controller.nextPage();

    expect(controller.current, 2);
    expect(repository.lastCurrent, 2);
    controller.dispose();
  });

  test('清空关键词回到 idle', () async {
    final controller = GallerySearchController(
      repository: FakeGalleryRepository(
        items: <GalleryEntry>[sampleGalleryEntry()],
      ),
    );

    await controller.search('芙莉莲');
    controller.clear();

    expect(controller.phase, GalleryPhase.idle);
    expect(controller.hasSearched, isFalse);
    controller.dispose();
  });
}
