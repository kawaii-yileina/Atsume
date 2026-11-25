import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/backend/local_api_client.dart';
import 'package:nexus_desktop/features/catalog/data/catalog_repository.dart'
    show CatalogException;
import 'package:nexus_desktop/features/gallery/data/gallery_repository.dart';
import 'package:nexus_desktop/features/gallery/model/gallery_models.dart';

/// 记录请求参数并返回固定 JSON 的测试客户端。
class RecordingApiClient extends LocalApiClient {
  RecordingApiClient(this.response, {this.error}) : super(port: 17890);

  final dynamic response;
  final Object? error;
  String? method;
  String? path;
  Map<String, String>? query;
  Object? body;

  @override
  Future<dynamic> request(
    String method,
    String path, {
    Map<String, String>? query,
    Object? body,
    Duration timeout = const Duration(seconds: 30),
  }) async {
    this.method = method;
    this.path = path;
    this.query = query;
    this.body = body;
    if (error != null) {
      throw error!;
    }
    return response;
  }
}

void main() {
  test('图库搜索使用后端允许的每页 20 条，并补全相对图片地址', () async {
    final client = RecordingApiClient(<String, dynamic>{
      'dataList': <dynamic>[
        <String, dynamic>{
          'kind': 'gallery',
          'title': '示例图集',
          'url': 'https://example.test/g/1',
          'displayUrl': '/api/image/proxy?src=1',
        },
      ],
      'total': 1,
    });
    final repository = HttpGalleryRepository(client: client);

    final page = await repository.search(
      keyword: 'cosplay',
      type: GalleryType.album,
      current: 2,
      sources: const <String>{'cosplaytele'},
    );

    expect(client.method, 'POST');
    expect(client.path, '/search/type');
    final body = client.body as Map<String, Object>;
    expect(body['searchText'], 'cosplay');
    expect(body['type'], 'album');
    expect(body['current'], 2);
    expect(body['pageSize'], 20);
    expect(body['sources'], <String>['cosplaytele']);
    expect(page.total, 1);
    expect(
      page.items.single.displayUrl,
      'http://127.0.0.1:17890/api/image/proxy?src=1',
    );
  });

  test('图集详情把相对 displayUrl 补成本地绝对地址', () async {
    final client = RecordingApiClient(<String, dynamic>{
      'title': '示例图集',
      'items': <dynamic>[
        <String, dynamic>{
          'type': 'image',
          'url': 'https://img.test/1.jpg',
          'displayUrl': '/api/image/proxy?src=1',
        },
      ],
    });
    final repository = HttpGalleryRepository(client: client);

    final detail = await repository.loadDetail('https://example.test/g/1');

    expect(client.method, 'GET');
    expect(client.path, '/gallery/detail');
    expect(client.query?['url'], 'https://example.test/g/1');
    expect(
      detail.items.single.displayUrl,
      'http://127.0.0.1:17890/api/image/proxy?src=1',
    );
  });

  test('没有指定来源时不发送 sources 字段，并回填 favoritedKeys', () async {
    final client = RecordingApiClient(<String, dynamic>{
      'dataList': <dynamic>[],
      'total': 0,
      'favoritedKeys': <dynamic>['album:https://example.test/g/1', ''],
    });
    final repository = HttpGalleryRepository(client: client);

    final page = await repository.search(
      keyword: 'cosplay',
      type: GalleryType.illustration,
    );

    final body = client.body as Map<String, Object>;
    expect(body.containsKey('sources'), isFalse);
    expect(body['type'], 'illustration');
    expect(page.favoritedKeys, <String>{'album:https://example.test/g/1'});
  });

  test('详情返回非对象时抛出可读错误，不静默返回空图集', () async {
    final repository = HttpGalleryRepository(
      client: RecordingApiClient(<dynamic>[]),
    );

    expect(
      () => repository.loadDetail('https://example.test/g/1'),
      throwsA(
        isA<CatalogException>().having(
          (error) => error.message,
          'message',
          '图集详情格式不正确',
        ),
      ),
    );
  });

  test('热门词读取失败时降级为空列表，不影响搜索', () async {
    final repository = HttpGalleryRepository(
      client: RecordingApiClient(
        null,
        error: const CatalogException('热门词接口超时'),
      ),
    );

    expect(await repository.hotKeywords(), isEmpty);
  });
}
