import 'package:nexus_desktop/features/favorites/data/favorite_repository.dart';
import 'package:nexus_desktop/features/favorites/model/favorite_status.dart';

/// 测试用收藏仓库：记录最后一次收藏参数，不访问本地服务。
class FakeFavoriteRepository implements FavoriteRepository {
  FakeFavoriteRepository({this.status, this.collectError});

  FavoriteStatus? status;

  /// 非空时 collect 抛出该异常，用于验证失败提示。
  Object? collectError;
  int collectCalls = 0;
  int removeCalls = 0;
  String? lastContentType;
  String? lastContentKey;

  @override
  Future<FavoriteRecord?> find({
    required String contentType,
    required String contentKey,
  }) async {
    lastContentType = contentType;
    lastContentKey = contentKey;
    final current = status;
    if (current == null) {
      return null;
    }
    return FavoriteRecord(id: 1, status: current);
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
    collectCalls++;
    lastContentType = contentType;
    lastContentKey = contentKey;
    if (collectError != null) {
      throw collectError!;
    }
    this.status = status;
  }

  @override
  Future<void> remove({
    required String contentType,
    required String contentKey,
  }) async {
    removeCalls++;
    lastContentType = contentType;
    lastContentKey = contentKey;
    status = null;
  }
}
