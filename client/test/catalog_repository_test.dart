import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/backend/local_api_client.dart';
import 'package:nexus_desktop/features/catalog/data/catalog_repository.dart';

/// 详情页图片统一走后端图片代理，避免 Flutter 直连 Bangumi 图床。
void main() {
  test('图片代理地址指向本地接口并转义原始图片地址', () {
    final repository = HttpCatalogRepository(
      client: const LocalApiClient(port: 17890),
    );
    const source = 'https://lain.bgm.tv/pic/crt/g/a b.jpg?x=1&y=2';

    final proxied = repository.imageProxyUrl(source);

    expect(proxied, startsWith('http://127.0.0.1:17890/api/image/proxy?src='));
    expect(proxied, contains(Uri.encodeQueryComponent(source)));
    expect(repository.imageProxyUrl(''), '');
    expect(repository.imageProxyUrl('/relative'), '/relative');
  });
}
