import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/backend/local_api_client.dart';
import 'package:nexus_desktop/features/player/controller/player_danmaku_controller.dart';
import 'package:nexus_desktop/features/player/data/danmaku_repository.dart';
import 'package:nexus_desktop/features/player/model/danmaku_models.dart';
import 'package:nexus_desktop/features/player/model/playback_session.dart';

class _RecordingRepository extends DanmakuRepository {
  _RecordingRepository() : super(client: const LocalApiClient(port: 0));

  final List<int> matchedEpisodes = <int>[];
  final List<String> commentEpisodes = <String>[];

  static const DanmakuAnime anime = DanmakuAnime(
    source: 'bilibili',
    id: '445',
    title: '测试番剧',
    subtitle: '',
    coverUrl: '',
    year: '2013',
    episodeCount: 2,
  );

  static const List<DanmakuEpisode> episodeList = <DanmakuEpisode>[
    DanmakuEpisode(index: 1, title: '第 1 集', id: 'cid-1', durationSeconds: 0),
    DanmakuEpisode(index: 2, title: '第 2 集', id: 'cid-2', durationSeconds: 0),
  ];

  @override
  Future<List<DanmakuSourceInfo>> sources() async {
    return const <DanmakuSourceInfo>[
      DanmakuSourceInfo(id: 'bilibili', name: 'B站', enabled: true, message: ''),
    ];
  }

  @override
  Future<DanmakuMatch> match({
    required String source,
    required int bangumiId,
    required String title,
    required String airDate,
    required int episode,
  }) async {
    matchedEpisodes.add(episode);
    return DanmakuMatch(
      source: source,
      anime: anime,
      episodes: episodeList,
      matchedEpisodeIndex: episode - 1,
      message: '',
    );
  }

  @override
  Future<List<DanmakuComment>> comments({
    required String source,
    required String episodeId,
  }) async {
    commentEpisodes.add(episodeId);
    return const <DanmakuComment>[
      DanmakuComment(time: 1, mode: 1, color: 0xFFFFFF, content: '测试'),
    ];
  }
}

const PlaybackSession _session = PlaybackSession(
  seriesTitle: '测试番剧',
  episodes: <PlaybackEpisode>[
    PlaybackEpisode(
      index: 1,
      sources: <PlaybackSource>[
        PlaybackSource(label: '测试', quality: '1080p', url: 'http://test/1'),
      ],
    ),
    PlaybackEpisode(
      index: 2,
      sources: <PlaybackSource>[
        PlaybackSource(label: '测试', quality: '1080p', url: 'http://test/2'),
      ],
    ),
  ],
  bangumiId: 56091,
  airDate: '2013-04-07',
);

void main() {
  test('切换集数后重新匹配并读取对应分集弹幕', () async {
    final repository = _RecordingRepository();
    final controller = PlayerDanmakuController(
      repository: repository,
      session: _session,
    );

    await controller.start();
    expect(repository.matchedEpisodes, <int>[1]);
    expect(repository.commentEpisodes, <String>['cid-1']);
    expect(controller.comments, isNotEmpty);

    await controller.onEpisodeChanged(1);
    expect(repository.matchedEpisodes, <int>[1, 2]);
    expect(repository.commentEpisodes, <String>['cid-1', 'cid-2']);

    controller.dispose();
  });
}
