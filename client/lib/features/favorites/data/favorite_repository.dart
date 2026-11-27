import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/backend/backend_controller.dart';
import '../../../core/backend/local_api_client.dart';
import '../model/favorite_status.dart';

/// 一条收藏记录的最小信息：收藏菜单只需要 id 与状态。
class FavoriteRecord {
  const FavoriteRecord({required this.id, required this.status});

  final int id;
  final FavoriteStatus status;
}

/// 跨源收藏接口。
abstract interface class FavoriteRepository {
  /// 查询当前收藏状态；未收藏返回 null。
  Future<FavoriteRecord?> find({
    required String contentType,
    required String contentKey,
  });

  /// 按指定状态收藏；已收藏时直接更新状态，不会产生新记录。
  Future<void> collect({
    required String contentType,
    required String source,
    required String contentKey,
    required String title,
    required FavoriteStatus status,
    String coverUrl = '',
    String detailUrl = '',
    List<String> tags = const <String>[],
  });

  /// 按类型 + 内容键取消收藏。
  Future<void> remove({
    required String contentType,
    required String contentKey,
  });
}

final Provider<FavoriteRepository> favoriteRepositoryProvider =
    Provider<FavoriteRepository>(
      (ref) =>
          HttpFavoriteRepository(client: ref.watch(localApiClientProvider)),
    );

class HttpFavoriteRepository implements FavoriteRepository {
  HttpFavoriteRepository({required this.client});

  final LocalApiClient client;

  @override
  Future<FavoriteRecord?> find({
    required String contentType,
    required String contentKey,
  }) async {
    final data = await client.request(
      'GET',
      '/favorite/status',
      query: <String, String>{
        'contentType': contentType,
        'contentKey': contentKey,
      },
      timeout: const Duration(seconds: 10),
    );
    if (data is! Map<String, dynamic>) {
      return null;
    }
    final id = data['id'];
    return FavoriteRecord(
      id: id is num ? id.toInt() : 0,
      status: FavoriteStatus.fromValue(data['status'] as String?),
    );
  }

  @override
  Future<void> collect({
    required String contentType,
    required String source,
    required String contentKey,
    required String title,
    required FavoriteStatus status,
    String coverUrl = '',
    String detailUrl = '',
    List<String> tags = const <String>[],
  }) async {
    await client.request(
      'POST',
      '/favorite/collect',
      query: <String, String>{'status': status.value},
      body: <String, Object>{
        'contentType': contentType,
        'source': source,
        'contentKey': contentKey,
        'title': title,
        'coverUrl': coverUrl,
        'detailUrl': detailUrl,
        'status': status.value,
        'tags': tags,
      },
      timeout: const Duration(seconds: 20),
    );
  }

  @override
  Future<void> remove({
    required String contentType,
    required String contentKey,
  }) async {
    await client.request(
      'DELETE',
      '/favorite/my',
      query: <String, String>{
        'contentType': contentType,
        'contentKey': contentKey,
      },
      timeout: const Duration(seconds: 15),
    );
  }
}
