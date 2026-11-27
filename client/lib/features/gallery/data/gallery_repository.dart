import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/backend/backend_controller.dart';
import '../../../core/backend/local_api_client.dart';
import '../../../core/backend/local_api_exception.dart';
import '../../catalog/model/work_models.dart'
    show CatalogSource, SearchSourceHealth;
import '../model/gallery_models.dart';

/// 图库搜索与详情接口。
abstract interface class GalleryRepository {
  Future<GallerySearchPage> search({
    required String keyword,
    required GalleryType type,
    int current = 1,
    int pageSize = 20,
    Set<String> sources = const <String>{},
  });

  Future<List<CatalogSource>> listSources(GalleryType type);

  Future<GalleryDetail> loadDetail(String url);

  Future<List<String>> hotKeywords();
}

final Provider<GalleryRepository> galleryRepositoryProvider =
    Provider<GalleryRepository>(
      (ref) => HttpGalleryRepository(client: ref.watch(localApiClientProvider)),
    );

/// 直接调用本地 Spring Boot 的实现。
class HttpGalleryRepository implements GalleryRepository {
  HttpGalleryRepository({required this.client});

  final LocalApiClient client;

  @override
  Future<GallerySearchPage> search({
    required String keyword,
    required GalleryType type,
    int current = 1,
    int pageSize = 20,
    Set<String> sources = const <String>{},
  }) async {
    final data = await client.request(
      'POST',
      '/search/type',
      body: <String, Object>{
        'searchText': keyword,
        'type': type.value,
        'current': current,
        'pageSize': pageSize,
        if (sources.isNotEmpty) 'sources': sources.toList(),
      },
      // 图库脚本仍要访问外部站点，和索引页保持同样的等待时间。
      timeout: const Duration(seconds: 90),
    );
    final map = data is Map<String, dynamic> ? data : <String, dynamic>{};
    final items = (map['dataList'] as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(GalleryEntry.fromJson)
        .map(
          (entry) => entry.displayUrl.isEmpty
              ? entry
              : entry.copyWith(
                  displayUrl: client.absoluteUrl(entry.displayUrl),
                ),
        )
        .toList();
    final quality = map['quality'] is Map<String, dynamic>
        ? map['quality'] as Map<String, dynamic>
        : const <String, dynamic>{};
    final sourceWarnings =
        (quality['degradedSources'] as List<dynamic>? ?? <dynamic>[])
            .whereType<Map<String, dynamic>>()
            .map(SearchSourceHealth.fromJson)
            .where((item) => item.name.isNotEmpty)
            .toList();
    return GallerySearchPage(
      items: items,
      total: (map['total'] as num?)?.toInt() ?? 0,
      current: current,
      pageSize: pageSize,
      favoritedKeys: (map['favoritedKeys'] as List<dynamic>? ?? <dynamic>[])
          .map((key) => key.toString())
          .where((key) => key.isNotEmpty)
          .toSet(),
      sourceWarnings: sourceWarnings,
    );
  }

  @override
  Future<List<CatalogSource>> listSources(GalleryType type) async {
    final data = await client.request(
      'GET',
      '/search/sources',
      query: <String, String>{'type': type.value},
      timeout: const Duration(seconds: 15),
    );
    return (data as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(
          (item) => CatalogSource(
            name: item['name'] as String? ?? '',
            displayName: item['displayName'] as String? ?? '',
          ),
        )
        .where((item) => item.name.isNotEmpty)
        .toList();
  }

  @override
  Future<GalleryDetail> loadDetail(String url) async {
    final data = await client.request(
      'GET',
      '/gallery/detail',
      query: <String, String>{'url': url},
      timeout: const Duration(seconds: 60),
    );
    if (data is! Map<String, dynamic>) {
      throw const CatalogException('图集详情格式不正确');
    }
    return GalleryDetail.fromJson(data, resolveUrl: client.absoluteUrl);
  }

  @override
  Future<List<String>> hotKeywords() async {
    try {
      final data = await client.request(
        'GET',
        '/search/hot',
        query: const <String, String>{'limit': '8'},
        timeout: const Duration(seconds: 8),
      );
      return (data as List<dynamic>? ?? <dynamic>[])
          .whereType<Map<String, dynamic>>()
          .map((item) => item['keyword'] as String? ?? '')
          .where((item) => item.isNotEmpty)
          .toList();
    } on CatalogException {
      // 热门词只是入口辅助信息，失败时不影响搜索。
      return const <String>[];
    }
  }
}
