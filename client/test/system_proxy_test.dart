import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/network/system_proxy.dart';

void main() {
  test('解析普通 host:port 和协议分段写法', () {
    expect(
      SystemProxyConfig.parseProxyServer('127.0.0.1:7890'),
      '127.0.0.1:7890',
    );
    expect(
      SystemProxyConfig.parseProxyServer(
        'http=127.0.0.1:7890;https=127.0.0.1:7891',
      ),
      '127.0.0.1:7891',
    );
    expect(
      SystemProxyConfig.parseProxyServer('http://127.0.0.1:7890/'),
      '127.0.0.1:7890',
    );
  });

  test('SOCKS 和无效值不会被当成 HTTP 代理', () {
    expect(SystemProxyConfig.parseProxyServer('socks=127.0.0.1:7890'), isNull);
    expect(SystemProxyConfig.parseProxyServer(''), isNull);
    expect(SystemProxyConfig.parseProxyServer('127.0.0.1'), isNull);
  });

  test('本地地址始终直连，远程地址走代理', () {
    const config = SystemProxyConfig(server: '127.0.0.1:7890');

    expect(config.findProxy(Uri.parse('http://127.0.0.1:17890/api')), 'DIRECT');
    expect(config.findProxy(Uri.parse('http://localhost:17890/api')), 'DIRECT');
    expect(
      config.findProxy(Uri.parse('https://lain.bgm.tv/pic/cover.jpg')),
      'PROXY 127.0.0.1:7890',
    );
  });

  test('直连列表支持精确域名、通配符和 <local>', () {
    const config = SystemProxyConfig(
      server: '127.0.0.1:7890',
      bypass: <String>[
        'example.com',
        '*.trusted.test',
        '*zhihu.com',
        '<local>',
      ],
    );

    expect(config.isBypassed('example.com'), isTrue);
    expect(config.isBypassed('a.example.com'), isTrue);
    expect(config.isBypassed('cdn.trusted.test'), isTrue);
    expect(config.isBypassed('www.zhihu.com'), isTrue);
    expect(config.isBypassed('intranet'), isTrue);
    expect(config.isBypassed('lain.bgm.tv'), isFalse);
  });

  test('内置国内内容源始终直连', () {
    const config = SystemProxyConfig(server: '127.0.0.1:7890');

    expect(
      config.findProxy(Uri.parse('https://www.tadu.com/book/1/')),
      'DIRECT',
    );
    expect(config.findProxy(Uri.parse('https://www.mkzhan.com/1/')), 'DIRECT');
    expect(
      config.findProxy(Uri.parse('https://oss.mkzcdn.com/cover.jpg')),
      'DIRECT',
    );
    expect(config.findProxy(Uri.parse('https://www.agedm.io/')), 'DIRECT');
    expect(
      config.findProxy(Uri.parse('https://cj.ffzyapi.com/api.php')),
      'PROXY 127.0.0.1:7890',
    );
  });

  test('注册表未启用代理时不安装代理', () {
    expect(
      buildProxyConfig(
        enabledValue: '0x0',
        serverValue: '127.0.0.1:7890',
        overrideValue: '',
      ),
      isNull,
    );
    final config = buildProxyConfig(
      enabledValue: '0x1',
      serverValue: '127.0.0.1:7890',
      overrideValue: '<local>;127.*',
      noProxyEnv: 'internal.test',
    );
    expect(config, isNotNull);
    expect(config!.server, '127.0.0.1:7890');
    expect(config.isBypassed('internal.test'), isTrue);
  });
}
