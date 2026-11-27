import '../model/playback_session.dart';

/// 开发期直达剧场用的会话。
///
/// 正式版本由搜索页 / 详情页构造 [PlaybackSession]，这个文件只服务于
/// `--theater` 调试入口和设计走查，不进入产品流程。
PlaybackSession buildDevPlaybackSession({
  String? url,
  String? referer,
  int bangumiId = 0,
  String airDate = '',
}) {
  final headers = <String, String>{
    'User-Agent':
        'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
        '(KHTML, like Gecko) Chrome/124.0 Safari/537.36',
    if (referer != null && referer.isNotEmpty) 'Referer': referer,
  };

  // 开发用的本地测试服务会校验 Referer，默认带上。
  final localHeaders = <String, String>{
    ...headers,
    'Referer': (referer != null && referer.isNotEmpty)
        ? referer
        : 'https://atsume.test/player',
  };

  if (url != null && url.isNotEmpty) {
    return PlaybackSession(
      seriesTitle: '媒体验证片源',
      episodes: <PlaybackEpisode>[
        PlaybackEpisode(
          index: 1,
          title: '自定义地址',
          sources: <PlaybackSource>[
            PlaybackSource(
              label: '自定义',
              quality: '—',
              url: url,
              headers: localHeaders,
            ),
          ],
        ),
      ],
      // 需要走查弹幕时用 --bangumi-id 和 --air-date 传入真实条目；
      // 默认留空，避免开发入口自动挂上与片源无关的弹幕。
      bangumiId: bangumiId,
      airDate: airDate,
    );
  }

  return PlaybackSession(
    seriesTitle: '媒体验证片源',
    episodes: <PlaybackEpisode>[
      PlaybackEpisode(
        index: 1,
        title: '1080p 测试',
        sources: <PlaybackSource>[
          PlaybackSource(
            label: '本地测试',
            quality: '1080p',
            url: 'http://127.0.0.1:8123/still1080.mp4',
            headers: localHeaders,
          ),
        ],
      ),
      PlaybackEpisode(
        index: 2,
        title: '720p 测试',
        sources: <PlaybackSource>[
          PlaybackSource(
            label: '本地测试',
            quality: '720p',
            url: 'http://127.0.0.1:8123/720p.mp4',
            headers: localHeaders,
          ),
        ],
      ),
      PlaybackEpisode(
        index: 3,
        title: '4K 测试',
        sources: <PlaybackSource>[
          PlaybackSource(
            label: '本地测试',
            quality: '4K',
            url: 'http://127.0.0.1:8123/4k.mp4',
            headers: localHeaders,
          ),
        ],
      ),
    ],
    danmakuAvailable: false,
    danmakuDisabledReason: '弹幕服务未配置',
    bangumiId: bangumiId,
    airDate: airDate,
  );
}
