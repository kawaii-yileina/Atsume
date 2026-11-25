import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/backend/local_api_client.dart';

/// 本地接口地址拼装：查询参数必须走 query，不能拼进 path。
void main() {
  test('查询参数进 query，不会被当成路径的一部分', () {
    const client = LocalApiClient(port: 17890);
    final uri = client.uri('/discover/archive', <String, String>{
      'years': '2025,2024',
    });

    expect(uri.path, '/api/discover/archive');
    expect(uri.queryParameters['years'], '2025,2024');
    // 之前的写法把 ?years= 拼进 path，被转义成 %3F 后后端返回 404
    expect(uri.toString(), isNot(contains('%3F')));
  });

  test('没有查询参数时不带问号', () {
    const client = LocalApiClient(port: 17890);
    final uri = client.uri('/discover/archive');

    expect(uri.toString(), 'http://127.0.0.1:17890/api/discover/archive');
    expect(uri.hasQuery, isFalse);
  });
}
