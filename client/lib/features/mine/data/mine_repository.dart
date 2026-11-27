import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/backend/backend_controller.dart';
import '../../../core/backend/local_api_client.dart';
import '../../favorites/model/favorite_status.dart';
import '../model/content_category.dart';
import '../model/mine_models.dart';

/// 「我的」页需要的个人数据接口。
///
/// 收藏与观看记录都在本地 Spring Boot 里，下载是磁盘目录扫描，分开实现，
/// 页面不直接拼 HTTP 或文件路径。
abstract interface class MineRepository {
  Future<FavoritePage> listFavorites({
    required FavoriteStatus status,
    ContentCategory category = ContentCategory.all,
    int current = 1,
    int pageSize = 24,
  });

  Future<ProgressPage> listProgress({
    ContentCategory category = ContentCategory.all,
    int current = 1,
    int pageSize = 20,
  });

  Future<void> deleteProgress(int id);
}

final Provider<MineRepository> mineRepositoryProvider =
    Provider<MineRepository>(
      (ref) => HttpMineRepository(client: ref.watch(localApiClientProvider)),
    );

class HttpMineRepository implements MineRepository {
  HttpMineRepository({required this.client});

  final LocalApiClient client;

  @override
  Future<FavoritePage> listFavorites({
    required FavoriteStatus status,
    ContentCategory category = ContentCategory.all,
    int current = 1,
    int pageSize = 24,
  }) async {
    final data = await client.request(
      'GET',
      '/favorite/my/list',
      query: <String, String>{
        'current': '$current',
        'pageSize': '$pageSize',
        'status': status.value,
        if (!category.isAll) 'category': category.value,
      },
      timeout: const Duration(seconds: 20),
    );
    final map = data is Map<String, dynamic> ? data : <String, dynamic>{};
    final items = (map['records'] as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(FavoriteEntry.fromJson)
        .toList();
    return FavoritePage(
      items: items,
      total: (map['total'] as num?)?.toInt() ?? items.length,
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
    final data = await client.request(
      'GET',
      '/work/progress/list',
      query: <String, String>{
        'current': '$current',
        'pageSize': '$pageSize',
        if (!category.isAll) 'category': category.value,
      },
      timeout: const Duration(seconds: 20),
    );
    final map = data is Map<String, dynamic> ? data : <String, dynamic>{};
    final items = (map['records'] as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(ProgressEntry.fromJson)
        .toList();
    return ProgressPage(
      items: items,
      total: (map['total'] as num?)?.toInt() ?? items.length,
      current: current,
      pageSize: pageSize,
    );
  }

  @override
  Future<void> deleteProgress(int id) async {
    await client.request(
      'DELETE',
      '/work/progress/$id',
      timeout: const Duration(seconds: 15),
    );
  }
}
