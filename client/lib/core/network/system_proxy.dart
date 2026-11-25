import 'dart:async';
import 'dart:io';

import 'package:flutter/foundation.dart';

/// 代理模式，与后端 `script.proxy-mode` 的取值一致。
enum ProxyMode {
  system('system', '跟随系统'),
  direct('direct', '直连'),
  manual('manual', '手动代理');

  const ProxyMode(this.value, this.label);

  final String value;
  final String label;

  static ProxyMode fromValue(String? value) {
    return ProxyMode.values.firstWhere(
      (mode) => mode.value == value,
      orElse: () => ProxyMode.system,
    );
  }
}

/// Windows 系统代理配置。
///
/// Flutter/Dart 的 `HttpClient` 默认直连，不会读取系统代理设置；用户开着代理时
/// 会出现“浏览器能打开、应用里所有图片裂开”的问题。这里读取 WinINET 设置，
/// 把代理装进 `HttpOverrides`，让 `Image.network` 和本地 API 客户端都走同一条规则。
class SystemProxyConfig {
  const SystemProxyConfig({
    required this.server,
    this.bypass = const <String>[],
  });

  /// `host:port`，不含 scheme。
  final String server;

  /// 直连主机列表，支持 `*.example.com`、`*example.com`、`<local>` 和精确域名。
  final List<String> bypass;

  /// 应用内置的国内内容源后缀，与后端默认直连列表保持一致。
  static const List<String> _directSuffixes = <String>[
    'agedm.io',
    'tadu.com',
    'mkzhan.com',
    'mkzcdn.com',
  ];

  /// 给 [HttpClient.findProxy] 用的规则。
  String findProxy(Uri uri) {
    if (uri.scheme != 'http' && uri.scheme != 'https') {
      return 'DIRECT';
    }
    final host = uri.host.toLowerCase();
    if (isBypassed(host)) {
      return 'DIRECT';
    }
    return 'PROXY $server';
  }

  bool isBypassed(String rawHost) {
    final host = rawHost.toLowerCase();
    // 本地服务必须直连，否则后端 API 也会被塞进代理。
    if (host == 'localhost' ||
        host == '::1' ||
        host == '0.0.0.0' ||
        host.startsWith('127.') ||
        host.endsWith('.local')) {
      return true;
    }
    // 应用内置的国内内容源直接连：这些站点走代理反而更容易被节点挡住，
    // 且和后端 `proxyBypassHosts` 的默认值保持一致。
    for (final suffix in _directSuffixes) {
      if (host == suffix || host.endsWith('.$suffix')) {
        return true;
      }
    }
    for (final raw in bypass) {
      final pattern = raw.trim().toLowerCase();
      if (pattern.isEmpty) {
        continue;
      }
      if (pattern == '<local>') {
        if (!host.contains('.')) {
          return true;
        }
        continue;
      }
      if (pattern.contains('*')) {
        final regex = RegExp(
          '^${RegExp.escape(pattern).replaceAll(r'\*', '.*')}\$',
        );
        if (regex.hasMatch(host)) {
          return true;
        }
        // IE 的写法经常省略点号，例如 `*zhihu.com`，也要匹配其子域名。
        final suffix = pattern.replaceFirst(RegExp(r'^\*\.?'), '');
        if (suffix.isNotEmpty &&
            (host == suffix || host.endsWith('.$suffix'))) {
          return true;
        }
        continue;
      }
      if (host == pattern || host.endsWith('.$pattern')) {
        return true;
      }
    }
    return false;
  }

  /// 解析注册表里的 `ProxyServer` 值，兼容 `http=...;https=...` 形式。
  static String? parseProxyServer(String raw) {
    var value = raw.trim();
    if (value.isEmpty) {
      return null;
    }
    if (value.contains('=')) {
      final entries = <String, String>{};
      for (final part in value.split(';')) {
        final index = part.indexOf('=');
        if (index <= 0) {
          continue;
        }
        entries[part.substring(0, index).trim().toLowerCase()] = part
            .substring(index + 1)
            .trim();
      }
      value = entries['https'] ?? entries['http'] ?? '';
    }
    if (value.isEmpty) {
      return null;
    }
    final lower = value.toLowerCase();
    if (lower.startsWith('socks')) {
      // Dart 的 findProxy 只支持 HTTP 代理，SOCKS 交给系统代理或直连。
      return null;
    }
    value = value
        .replaceFirst(RegExp(r'^https?://', caseSensitive: false), '')
        .replaceAll('/', '');
    if (value.isEmpty || !value.contains(':')) {
      return null;
    }
    return value;
  }
}

/// 读取 Windows 当前用户的系统代理；没有启用时返回 null。
Future<SystemProxyConfig?> readWindowsSystemProxy() async {
  if (!Platform.isWindows) {
    return null;
  }
  const key =
      r'HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings';
  try {
    final results = await Future.wait(<Future<ProcessResult>>[
      Process.run('reg', <String>['query', key, '/v', 'ProxyEnable']),
      Process.run('reg', <String>['query', key, '/v', 'ProxyServer']),
      Process.run('reg', <String>['query', key, '/v', 'ProxyOverride']),
    ]).timeout(const Duration(seconds: 3));
    final values = <String, String>{
      'ProxyEnable': _registryValue(results[0].stdout.toString()),
      'ProxyServer': _registryValue(results[1].stdout.toString()),
      'ProxyOverride': _registryValue(results[2].stdout.toString()),
    };
    return buildProxyConfig(
      enabledValue: values['ProxyEnable'],
      serverValue: values['ProxyServer'],
      overrideValue: values['ProxyOverride'],
      noProxyEnv: Platform.environment['NO_PROXY'],
    );
  } on ProcessException {
    return null;
  } on TimeoutException {
    return null;
  }
}

/// 把注册表原始值组装成代理规则；独立出来便于测试。
SystemProxyConfig? buildProxyConfig({
  required String? enabledValue,
  required String? serverValue,
  required String? overrideValue,
  String? noProxyEnv,
}) {
  final enabled = (enabledValue ?? '').toLowerCase();
  final isEnabled = enabled.contains('0x1') || enabled.trim() == '1';
  if (!isEnabled) {
    return null;
  }
  final server = SystemProxyConfig.parseProxyServer(serverValue ?? '');
  if (server == null) {
    return null;
  }
  final bypass = <String>[
    ...(overrideValue ?? '').split(';'),
    ...(noProxyEnv ?? '').split(','),
  ].map((item) => item.trim()).where((item) => item.isNotEmpty).toList();
  return SystemProxyConfig(server: server, bypass: bypass);
}

/// 按用户设置安装全局代理。
///
/// - `system`：读取 Windows 系统代（没有启用则直连）；
/// - `direct`：明确直连，避免系统里残留的代理设置影响应用；
/// - `manual`：使用用户填写的 HTTP 代理，本地地址仍然直连。
Future<void> applyProxySettings({
  required ProxyMode mode,
  String host = '',
  int port = 0,
}) async {
  switch (mode) {
    case ProxyMode.direct:
      HttpOverrides.global = _DirectHttpOverrides();
      return;
    case ProxyMode.manual:
      final server = SystemProxyConfig.parseProxyServer('$host:$port');
      if (server == null) {
        // 手动配置不完整时退回系统代理，避免把网络完全断掉。
        await applySystemProxy();
        return;
      }
      HttpOverrides.global = _SystemProxyOverrides(
        SystemProxyConfig(server: server),
      );
      debugPrint('已应用手动代理：$server');
      return;
    case ProxyMode.system:
      await applySystemProxy();
      return;
  }
}

/// 安装系统代理；失败或未启用时保持直连。
Future<void> applySystemProxy() async {
  final config = await readWindowsSystemProxy();
  if (config == null) {
    HttpOverrides.global = _DirectHttpOverrides();
    return;
  }
  HttpOverrides.global = _SystemProxyOverrides(config);
  debugPrint('已应用系统代理：${config.server}');
}

String _registryValue(String output) {
  for (final line in output.split(RegExp(r'\r?\n'))) {
    final match = RegExp(r'\s(REG_SZ|REG_DWORD)\s+(.*)$').firstMatch(line);
    if (match != null) {
      final value = match.group(2)?.trim() ?? '';
      return value;
    }
  }
  return '';
}

class _SystemProxyOverrides extends HttpOverrides {
  _SystemProxyOverrides(this.config);

  final SystemProxyConfig config;

  @override
  HttpClient createHttpClient(SecurityContext? context) {
    final client = super.createHttpClient(context);
    client.findProxy = config.findProxy;
    return client;
  }
}

class _DirectHttpOverrides extends HttpOverrides {
  @override
  HttpClient createHttpClient(SecurityContext? context) {
    final client = super.createHttpClient(context);
    client.findProxy = (uri) => 'DIRECT';
    return client;
  }
}
