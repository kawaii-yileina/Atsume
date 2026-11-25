/// 交给播放引擎的媒体地址。
///
/// 页面只构造这个对象，不直接接触 media_kit 的 Media 类型。
class PlayerSource {
  const PlayerSource({
    required this.url,
    this.headers = const <String, String>{},
  });

  final String url;

  /// HTTP 请求头，目前用来带 Referer / User-Agent。
  final Map<String, String> headers;
}
