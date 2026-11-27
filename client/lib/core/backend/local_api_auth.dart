import 'dart:convert';
import 'dart:math';

/// 本次启动的本地接口令牌。
///
/// 后端只监听回环地址，但回环地址挡不住 DNS rebinding 和本机其它进程，
/// 所以每次启动由客户端生成一个随机令牌，通过环境变量交给 Java 进程，
/// 双方都只在内存里持有，不落盘、不写日志。
///
/// 图片、播放、SSE 和下载等子资源请求也走同一个令牌头；只有目标是回环地址时
/// 才附加，避免把令牌误发给外部站点。
class LocalApiAuth {
  LocalApiAuth._();

  static const String tokenHeader = 'X-Atsume-Token';

  static final Random _random = Random.secure();

  static String? _token;

  /// 当前令牌；尚未生成时为 null。
  static String? get token => _token;

  /// 生成并安装本次启动的令牌；重复调用返回同一个值。
  static String ensureToken() => _token ??= _generateToken();

  /// 测试专用：清空令牌，避免用例之间互相影响。
  static void reset() {
    _token = null;
    _backendPort = null;
  }

  /// 本次启动实际使用的后端端口；由 BackendService 在拉起进程前写入。
  static int? _backendPort;

  /// 记录本次启动的后端端口，令牌只发给这个端口。
  static void bindBackendPort(int port) {
    if (port > 0 && port < 65536) {
      _backendPort = port;
    }
  }

  /// 目标是本地后端时返回令牌请求头，外部地址返回空表。
  static Map<String, String> headersForUrl(String url) {
    final uri = Uri.tryParse(url);
    return uri == null ? const <String, String>{} : headersForUri(uri);
  }

  /// 判断地址是否指向本机后端。
  ///
  /// 必须同时匹配主机、端口和 `/api` 前缀：
  /// 脚本/图集返回 `http://127.0.0.1:其它端口/...` 时不能把令牌交出去，
  /// 否则本机任意 HTTP 服务都能拿到本次会话令牌并调用本地接口。
  static Map<String, String> headersForUri(Uri uri) {
    final value = _token;
    if (value == null || !isLocalBackendUri(uri)) {
      return const <String, String>{};
    }
    return <String, String>{tokenHeader: value};
  }

  static bool isLocalBackendUri(Uri uri) {
    final host = uri.host.toLowerCase();
    if (host != '127.0.0.1' && host != 'localhost' && host != '::1') {
      return false;
    }
    final port = _backendPort;
    if (port == null || uri.port != port) {
      return false;
    }
    return uri.path == '/api' || uri.path.startsWith('/api/');
  }

  static String _generateToken() {
    // 32 字节随机数，base64url 后 43 个字符；去掉补齐符号，方便塞进环境变量。
    final bytes = List<int>.generate(32, (_) => _random.nextInt(256));
    return base64Url.encode(bytes).replaceAll('=', '');
  }
}
