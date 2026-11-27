import 'package:flutter_test/flutter_test.dart';
import 'package:atsume/core/backend/local_api_auth.dart';

/// 会话令牌只发给本地后端，不能因为地址拼写差异泄露给外部站点。
void main() {
  setUp(() {
    LocalApiAuth.reset();
    LocalApiAuth.bindBackendPort(17890);
  });
  tearDown(LocalApiAuth.reset);

  test('令牌是 32 字节随机数，同一进程内保持不变', () {
    final first = LocalApiAuth.ensureToken();
    final second = LocalApiAuth.ensureToken();

    expect(first, second);
    // 32 字节 base64url 去掉补齐符后固定 43 个字符。
    expect(first.length, 43);
    expect(RegExp(r'^[A-Za-z0-9_-]+$').hasMatch(first), isTrue);
  });

  test('每次重置后生成新令牌', () {
    final first = LocalApiAuth.ensureToken();
    LocalApiAuth.reset();
    final second = LocalApiAuth.ensureToken();

    expect(second, isNot(first));
  });

  test('只有回环地址附加令牌头', () {
    LocalApiAuth.ensureToken();

    expect(
      LocalApiAuth.headersForUrl('http://127.0.0.1:17890/api/x'),
      isNotEmpty,
    );
    expect(
      LocalApiAuth.headersForUrl('http://localhost:17890/api/x'),
      isNotEmpty,
    );
    expect(LocalApiAuth.headersForUrl('http://[::1]:17890/api/x'), isNotEmpty);

    expect(LocalApiAuth.headersForUrl('https://evil.example/x.png'), isEmpty);
    // 前缀相似的域名不能被当成回环地址。
    expect(
      LocalApiAuth.headersForUrl('http://127.0.0.1.evil.example/x'),
      isEmpty,
    );
    expect(
      LocalApiAuth.headersForUrl('http://localhost.evil.example/x'),
      isEmpty,
    );
  });

  test('只给本次后端端口和 /api 路径附加令牌', () {
    LocalApiAuth.ensureToken();

    expect(
      LocalApiAuth.headersForUrl('http://127.0.0.1:17890/api/script/list'),
      isNotEmpty,
    );
    // 同主机不同端口是别的本机服务，不能拿到令牌。
    expect(
      LocalApiAuth.headersForUrl('http://127.0.0.1:18000/api/script/list'),
      isEmpty,
    );
    // 非 /api 路径也不是本地后端接口。
    expect(
      LocalApiAuth.headersForUrl('http://127.0.0.1:17890/other'),
      isEmpty,
    );
  });

  test('尚未生成令牌时不附加任何头', () {
    expect(LocalApiAuth.headersForUrl('http://127.0.0.1:17890/api/x'), isEmpty);
  });
}
