import 'package:atsume/features/catalog/data/catalog_repository.dart'
    show CatalogException;
import 'package:atsume/features/catalog/model/work_models.dart'
    show CatalogSource, SearchSourceHealth;
import 'package:atsume/features/gallery/data/gallery_repository.dart';
import 'package:atsume/features/gallery/model/gallery_models.dart';

/// 测试用图库仓库：所有网络行为换成固定数据。
class FakeGalleryRepository implements GalleryRepository {
  FakeGalleryRepository({
    this.items = const <GalleryEntry>[],
    this.total = 0,
    this.sources = const <CatalogSource>[
      CatalogSource(name: 'test', displayName: '测试图库'),
    ],
    this.hot = const <String>[],
    this.detail,
    this.favoritedKeys = const <String>{},
    this.sourceWarnings = const <SearchSourceHealth>[],
    this.searchError,
    this.detailError,
    this.sourcesError,
  });

  List<GalleryEntry> items;
  int total;
  List<CatalogSource> sources;
  List<String> hot;
  GalleryDetail? detail;

  /// 模拟后端回填的已收藏复合键。
  Set<String> favoritedKeys;
  List<SearchSourceHealth> sourceWarnings;
  CatalogException? searchError;
  CatalogException? detailError;
  CatalogException? sourcesError;

  int searchCalls = 0;
  int detailCalls = 0;
  GalleryType? lastType;
  String? lastKeyword;
  int? lastCurrent;
  int? lastPageSize;
  Set<String>? lastSources;
  String? lastDetailUrl;

  @override
  Future<GallerySearchPage> search({
    required String keyword,
    required GalleryType type,
    int current = 1,
    int pageSize = 20,
    Set<String> sources = const <String>{},
  }) async {
    searchCalls++;
    lastKeyword = keyword;
    lastType = type;
    lastCurrent = current;
    lastPageSize = pageSize;
    lastSources = sources;
    if (searchError != null) {
      throw searchError!;
    }
    return GallerySearchPage(
      items: items,
      total: total,
      current: current,
      pageSize: pageSize,
      favoritedKeys: favoritedKeys,
      sourceWarnings: sourceWarnings,
    );
  }

  @override
  Future<List<CatalogSource>> listSources(GalleryType type) async {
    if (sourcesError != null) {
      throw sourcesError!;
    }
    return sources;
  }

  @override
  Future<GalleryDetail> loadDetail(String url) async {
    detailCalls++;
    lastDetailUrl = url;
    if (detailError != null) {
      throw detailError!;
    }
    return detail ?? GalleryDetail(title: '图集', items: const <GalleryMedia>[]);
  }

  @override
  Future<List<String>> hotKeywords() async => hot;
}

GalleryEntry sampleGalleryEntry({
  String kind = 'gallery',
  String title = '示例图集',
  String sourceName = '测试图库',
}) {
  return GalleryEntry(
    kind: kind,
    title: title,
    url: 'https://example.test/gallery/1',
    galleryUrl: 'https://example.test/gallery/1',
    sourceName: sourceName,
  );
}

GalleryDetail sampleGalleryDetail({int images = 2, int videos = 0}) {
  return GalleryDetail(
    title: '示例图集',
    total: images + videos,
    sourceUrl: 'https://example.test/gallery/1',
    items: <GalleryMedia>[
      for (var i = 0; i < images; i++)
        GalleryMedia(type: 'image', url: 'https://example.test/image/$i.jpg'),
      for (var i = 0; i < videos; i++)
        GalleryMedia(type: 'video', url: 'https://example.test/video/$i'),
    ],
  );
}
