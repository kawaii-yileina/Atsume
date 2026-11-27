import '../../../core/backend/local_api_auth.dart';
import '../../../core/player/player_source.dart';

/// 为某一集按需解析真正可播放的地址。
///
/// 详情页拿到的剧集列表里，url 往往是播放页而不是视频直链；
/// 把解析逻辑留在数据侧，剧场页仍然只认 [PlaybackSource]。
typedef EpisodeSourceResolver = Future<PlaybackSource?> Function();

/// 解析剧集时发现需要人机验证，交给上层打开可见浏览器。
class PlaybackVerificationRequired implements Exception {
  const PlaybackVerificationRequired({required this.source, required this.url});

  final String source;
  final String url;

  @override
  String toString() => '需要人机验证：$source';
}

/// 一条可播放的源。
class PlaybackSource {
  const PlaybackSource({
    required this.label,
    required this.quality,
    required this.url,
    this.headers = const <String, String>{},
  });

  /// 源名称，例如站点或线路名
  final String label;

  /// 清晰度标签，例如 1080p / 4K
  final String quality;

  final String url;
  final Map<String, String> headers;

  PlayerSource toPlayerSource() => PlayerSource(
    url: url,
    // 播放地址可能是本地媒体代理：libmpv 的子请求也要带本次启动的令牌。
    // 外站直链不会命中 headersForUrl，仍按原样发送。
    headers: <String, String>{...LocalApiAuth.headersForUrl(url), ...headers},
  );
}

/// 一集。
class PlaybackEpisode {
  const PlaybackEpisode({
    required this.index,
    required this.sources,
    this.title = '',
    this.watched = false,
    this.resolveSource,
    this.pageUrl = '',
    this.unavailableReason = '该集暂时没有可播放地址',
  });

  /// 从 1 开始
  final int index;

  final List<PlaybackSource> sources;
  final String title;
  final bool watched;

  /// 为空时直接使用 [sources]；不为空时在打开这一集前调用。
  final EpisodeSourceResolver? resolveSource;

  /// 换集前原始页面地址（非媒体代理地址），观看进度用它记录“看到哪一集”。
  final String pageUrl;

  /// 解析不到地址时展示的原因。
  final String unavailableReason;

  String get label => '第 ${index.toString().padLeft(2, '0')} 集';
}

/// 一次放映需要的全部信息。
///
/// 剧场页只认这个模型，不认识后端接口；以后接搜索/详情时把真实数据填进来即可。
class PlaybackSession {
  const PlaybackSession({
    required this.seriesTitle,
    required this.episodes,
    this.initialEpisodeIndex = 0,
    this.initialSourceIndex = 0,
    this.danmakuAvailable = false,
    this.danmakuDisabledReason,
    this.onVerificationRequired,
    this.contentType = '',
    this.contentKey = '',
    this.coverUrl = '',
    this.detailUrl = '',
    this.sourceName = '',
    this.bangumiId = 0,
    this.airDate = '',
  });

  final String seriesTitle;
  final List<PlaybackEpisode> episodes;
  final int initialEpisodeIndex;
  final int initialSourceIndex;
  final bool danmakuAvailable;
  final String? danmakuDisabledReason;

  /// 按需解析遇到人机验证时调用；返回 true 表示验证完成，可以重试解析。
  final Future<bool> Function(String source, String url)?
  onVerificationRequired;

  /// 观看进度需要的作品信息；开发期直达剧场时为空，进度上报自动跳过。
  final String contentType;
  final String contentKey;
  final String coverUrl;
  final String detailUrl;
  final String sourceName;

  /// Bangumi 条目编号，0 表示没有匹配到；自动匹配 B 站弹幕用它。
  final int bangumiId;

  /// Bangumi 首播日期（yyyy-MM-dd），用于在 bangumi-data 里定位月份分片。
  final String airDate;

  PlaybackEpisode get initialEpisode => episodes[initialEpisodeIndex];

  bool get tracksProgress => contentKey.isNotEmpty && contentType.isNotEmpty;
}
