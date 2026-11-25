import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/features/catalog/data/catalog_repository.dart';
import 'package:nexus_desktop/features/catalog/model/work_models.dart';
import 'package:nexus_desktop/features/catalog/playback_session_builder.dart';
import 'package:nexus_desktop/features/player/model/playback_session.dart';

import 'fake_catalog_repository.dart';

void main() {
  test('剧集直链直接进入剧场，播放页地址按需解析', () async {
    final repository = FakeCatalogRepository(
      detail: WorkDetail(
        summary: sampleWork(),
        units: const <WorkUnit>[],
        resources: const <WorkResource>[
          WorkResource(kind: 'WATCH', url: 'https://cdn.test/2.m3u8'),
        ],
      ),
    );
    const source = SourceProbe(
      stage: 'READY',
      sourceName: '测试源',
      detailUrl: 'https://example.test/detail/1',
      available: true,
      units: <WorkUnit>[
        WorkUnit(index: 1, title: '第 1 集', url: 'https://cdn.test/1.m3u8'),
        WorkUnit(index: 2, title: '第 2 集', url: 'https://example.test/play/2'),
      ],
    );

    final session = buildPlaybackSession(
      seriesTitle: '葬送的芙莉莲',
      type: WorkType.anime,
      source: source,
      repository: repository,
      initialEpisodeIndex: 1,
    );

    expect(session.episodes, hasLength(2));
    expect(session.initialEpisodeIndex, 1);
    final firstSource = Uri.parse(session.episodes.first.sources.single.url);
    expect(firstSource.queryParameters['src'], 'https://cdn.test/1.m3u8');
    expect(firstSource.queryParameters['referer'], 'cdn.test');
    expect(session.episodes.first.resolveSource, isNull);

    final resolved = await session.episodes[1].resolveSource!();
    final resolvedUrl = Uri.parse(resolved!.url);
    expect(resolvedUrl.queryParameters['src'], 'https://cdn.test/2.m3u8');
    expect(resolvedUrl.queryParameters['referer'], 'example.test');
    expect(resolved.headers, isEmpty);
  });

  test('没有剧集但有 WATCH 资源时生成单集', () {
    const source = SourceProbe(
      stage: 'READY',
      sourceName: '测试源',
      detailUrl: 'https://example.test/detail/1',
      available: true,
      resources: <WorkResource>[
        WorkResource(kind: 'WATCH', url: 'https://cdn.test/movie.mp4'),
      ],
    );

    final session = buildPlaybackSession(
      seriesTitle: '测试作品',
      type: WorkType.anime,
      source: source,
      repository: FakeCatalogRepository(),
    );

    expect(session.episodes, hasLength(1));
    final fallback = Uri.parse(session.episodes.single.sources.single.url);
    expect(fallback.queryParameters['src'], 'https://cdn.test/movie.mp4');
  });

  test('播放页解析遇到人机验证时抛出验证请求', () async {
    final repository = FakeCatalogRepository(
      detailError: const CatalogException(
        '该来源需要人机验证',
        code: CatalogException.verificationRequiredCode,
      ),
    );
    const source = SourceProbe(
      stage: 'READY',
      sourceName: '测试源',
      detailUrl: 'https://example.test/detail/1',
      available: true,
      units: <WorkUnit>[
        WorkUnit(index: 1, title: '第 1 集', url: 'https://example.test/play/1'),
      ],
    );

    final session = buildPlaybackSession(
      seriesTitle: '测试作品',
      type: WorkType.anime,
      source: source,
      repository: repository,
    );

    expect(
      () => session.episodes.single.resolveSource!(),
      throwsA(
        isA<PlaybackVerificationRequired>()
            .having((error) => error.source, 'source', '测试源')
            .having((error) => error.url, 'url', 'https://example.test/play/1'),
      ),
    );
  });

  test('既没有剧集也没有 WATCH 资源时给出明确错误', () {
    const source = SourceProbe(
      stage: 'READY',
      sourceName: '测试源',
      detailUrl: 'https://example.test/detail/1',
      available: true,
    );

    expect(
      () => buildPlaybackSession(
        seriesTitle: '测试作品',
        type: WorkType.anime,
        source: source,
        repository: FakeCatalogRepository(),
      ),
      throwsA(isA<Exception>()),
    );
  });
}
