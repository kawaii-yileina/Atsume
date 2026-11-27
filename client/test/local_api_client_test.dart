import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:atsume/core/backend/local_api_auth.dart';
import 'package:atsume/core/backend/local_api_client.dart';

/// 本地接口地址拼装：查询参数必须走 query，不能拼进 path。
void main() {
  tearDown(LocalApiAuth.reset);

  test('查询参数进 query，不会被当成路径的一部分', () {
    const client = LocalApiClient(port: 17890);
    final uri = client.uri('/discover/archive', <String, String>{
      'years': '2025,2024',
    });

    expect(uri.path, '/api/discover/archive');
    expect(uri.queryParameters['years'], '2025,2024');
    // ?years= 必须作为查询参数，不能拼进 path 被转义成 %3F
    expect(uri.toString(), isNot(contains('%3F')));
  });

  test('没有查询参数时不带问号', () {
    const client = LocalApiClient(port: 17890);
    final uri = client.uri('/discover/archive');

    expect(uri.toString(), 'http://127.0.0.1:17890/api/discover/archive');
    expect(uri.hasQuery, isFalse);
  });

  test('请求本地接口时携带本次启动的会话令牌', () async {
    final token = LocalApiAuth.ensureToken();
    final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    addTearDown(() => server.close(force: true));

    String? receivedToken;
    server.listen((request) async {
      receivedToken = request.headers.value(LocalApiAuth.tokenHeader);
      request.response.headers.contentType = ContentType.json;
      request.response.write(
        jsonEncode(<String, Object?>{'code': 0, 'message': '', 'data': null}),
      );
      await request.response.close();
    });

    final client = LocalApiClient(port: server.port);
    await client.request('GET', '/script/list');

    expect(receivedToken, token);
  });
}
