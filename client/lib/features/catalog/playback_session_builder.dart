import '../player/model/playback_session.dart';
import 'data/catalog_repository.dart';
import 'model/work_models.dart';

/// 把选中的播放源转换成剧场能吃的 [PlaybackSession]。
///
/// 弹窗里用户点的是某一集，`initialEpisodeIndex` 指向它。
/// 剧集地址如果还是播放页，就生成按需解析器：真正切到那一集时才请求详情。
PlaybackSession buildPlaybackSession({
  required String seriesTitle,
  required WorkType type,
  required SourceProbe source,
  required CatalogRepository repository,
  int initialEpisodeIndex = 0,
  String contentKey = '',
  String coverUrl = '',
  String detailUrl = '',
  String sourceName = '',
  int bangumiId = 0,
  String airDate = '',
  Future<bool> Function(String source, String url)? onVerificationRequired,
}) {
  final watch = source.resources
      .where((item) => item.kind == 'WATCH' && item.url.isNotEmpty)
      .toList();

  final episodes = <PlaybackEpisode>[];
  if (source.units.isNotEmpty) {
    for (var i = 0; i < source.units.length; i++) {
      final unit = source.units[i];
      final index = unit.index ?? i + 1;
      final direct = _directPlayable(unit.url);
      episodes.add(
        PlaybackEpisode(
          index: index,
          title: unit.title,
          pageUrl: unit.url,
          sources: <PlaybackSource>[
            PlaybackSource(
              label: source.sourceName,
              quality: '自动',
              url: direct == null
                  ? unit.url
                  : repository.mediaProxyUrl(
                      direct,
                      refererHost: _hostOf(unit.url),
                      source: source.sourceName,
                    ),
            ),
          ],
          resolveSource: direct != null
              ? null
              : () => _resolveEpisode(
                  repository: repository,
                  title: seriesTitle,
                  type: type,
                  unit: unit,
                  sourceName: source.sourceName,
                ),
        ),
      );
    }
  }

  if (episodes.isEmpty) {
    final direct = watch.isEmpty ? null : _directPlayable(watch.first.url);
    final fallback = direct ?? (watch.isEmpty ? null : watch.first.url);
    if (fallback == null || fallback.isEmpty) {
      throw const CatalogException(
        '这个来源没有返回可播放的视频地址',
        detail: '可以换一个来源，或稍后重试。',
      );
    }
    episodes.add(
      PlaybackEpisode(
        index: 1,
        title: '正片',
        sources: <PlaybackSource>[
          PlaybackSource(
            label: source.sourceName,
            quality: watch.isEmpty
                ? '自动'
                : (watch.first.quality.isEmpty ? '自动' : watch.first.quality),
            url: repository.mediaProxyUrl(fallback, source: source.sourceName),
          ),
        ],
      ),
    );
  }

  return PlaybackSession(
    seriesTitle: seriesTitle,
    episodes: episodes,
    initialEpisodeIndex: initialEpisodeIndex.clamp(0, episodes.length - 1),
    danmakuAvailable: false,
    danmakuDisabledReason: '弹幕服务未配置',
    onVerificationRequired: onVerificationRequired,
    contentType: type.value,
    contentKey: contentKey,
    coverUrl: coverUrl,
    detailUrl: detailUrl,
    sourceName: sourceName.isNotEmpty ? sourceName : source.sourceName,
    bangumiId: bangumiId,
    airDate: airDate,
  );
}

Future<PlaybackSource?> _resolveEpisode({
  required CatalogRepository repository,
  required String title,
  required WorkType type,
  required WorkUnit unit,
  required String sourceName,
}) async {
  if (unit.url.isEmpty) {
    return null;
  }
  WorkDetail detail;
  try {
    detail = await repository.loadDetail(
      url: unit.url,
      title: title,
      type: type,
    );
  } on CatalogException catch (error) {
    if (error.requiresVerification) {
      throw PlaybackVerificationRequired(source: sourceName, url: unit.url);
    }
    rethrow;
  }
  final playable = _firstPlayable(detail);
  if (playable == null) {
    return null;
  }
  return PlaybackSource(
    label: sourceName,
    quality: '自动',
    // 远端直链统一走本地代理：Referer 由后端按来源页补，HTTPS 也交给 Java 客户端，
    // 避免随包 libmpv 在部分站点握手失败。
    url: repository.mediaProxyUrl(playable,
        refererHost: _hostOf(unit.url), source: sourceName),
  );
}

String? _hostOf(String url) {
  return Uri.tryParse(url)?.host;
}

String? _firstPlayable(WorkDetail detail) {
  for (final resource in detail.watchResources) {
    final direct = _directPlayable(resource.url);
    if (direct != null) {
      return direct;
    }
  }
  for (final unit in detail.units) {
    final direct = _directPlayable(unit.url);
    if (direct != null) {
      return direct;
    }
  }
  return null;
}

/// 判断是否为 mpv 可以直接打开的媒体地址。
String? _directPlayable(String url) {
  if (url.isEmpty) {
    return null;
  }
  final uri = Uri.tryParse(url);
  if (uri == null || !(uri.scheme == 'http' || uri.scheme == 'https')) {
    return null;
  }
  final path = uri.path.toLowerCase();
  const extensions = <String>['.m3u8', '.mp4', '.webm', '.ogg', '.mkv', '.flv'];
  return extensions.any(path.endsWith) ? url : null;
}
