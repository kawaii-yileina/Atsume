import 'dart:async';
import 'dart:typed_data';

import 'package:flutter/gestures.dart' show PointerDeviceKind;
import 'package:flutter/services.dart' show LogicalKeyboardKey;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:atsume/core/backend/local_api_client.dart';
import 'package:atsume/core/player/player_engine.dart';
import 'package:atsume/core/player/player_engine_provider.dart';
import 'package:atsume/core/player/player_source.dart';
import 'package:atsume/core/player/rtx_vsr_support.dart';
import 'package:atsume/design/theme.dart';
import 'package:atsume/design/tokens.dart';
import 'package:atsume/features/player/controller/theater_window.dart';
import 'package:atsume/features/player/data/danmaku_repository.dart';
import 'package:atsume/features/player/model/danmaku_models.dart';
import 'package:atsume/features/player/model/playback_session.dart';
import 'package:atsume/features/player/theater_page.dart';
import 'package:atsume/features/player/widgets/danmaku_settings_panel.dart';

class _FakePlayerEngine implements PlayerEngine {
  final StreamController<bool> _playing = StreamController<bool>.broadcast();
  final StreamController<Duration> _position =
      StreamController<Duration>.broadcast();
  final StreamController<Duration> _duration =
      StreamController<Duration>.broadcast();
  final StreamController<Duration> _buffer =
      StreamController<Duration>.broadcast();
  final StreamController<bool> _buffering = StreamController<bool>.broadcast();
  final StreamController<String> _error = StreamController<String>.broadcast();
  final StreamController<String> _shaderFailure =
      StreamController<String>.broadcast();
  final StreamController<int?> _width = StreamController<int?>.broadcast();

  final List<String> openedUrls = <String>[];
  ShaderQuality shaderQuality = ShaderQuality.off;
  ShaderStyle shaderStyle = ShaderStyle.auto;
  bool failRtx = false;
  bool fullscreenScaling = false;
  bool hardwareDecoding = true;
  int? audioTrack;
  int? subtitleTrack;
  double rate = 1;
  double volume = 100;
  int playOrPauseCalls = 0;
  bool _isPlaying = false;
  bool disposed = false;

  /// 控制 open 之后是否立刻发首帧信号；加载超时测试会关掉它。
  bool emitWidthOnOpen = true;

  @override
  bool get isPlaying => _isPlaying;

  @override
  Widget buildVideoSurface() => const ColoredBox(color: Color(0xFF000000));

  @override
  Stream<bool> get playingStream => _playing.stream;

  @override
  Stream<Duration> get positionStream => _position.stream;

  @override
  Stream<Duration> get durationStream => _duration.stream;

  @override
  Stream<Duration> get bufferStream => _buffer.stream;

  @override
  Stream<bool> get bufferingStream => _buffering.stream;

  @override
  Stream<String> get errorStream => _error.stream;

  @override
  Stream<String> get shaderFailureStream => _shaderFailure.stream;

  @override
  Stream<int?> get videoWidthStream => _width.stream;

  void emitShaderFailure(String message) => _shaderFailure.add(message);

  void emitPlaying(bool value) {
    _isPlaying = value;
    _playing.add(value);
  }

  @override
  Future<void> initialize() async {}

  @override
  Future<void> open(PlayerSource source) async {
    openedUrls.add(source.url);
    _duration.add(const Duration(minutes: 24));
    // 加载失败测试只发 duration，不发首帧，模拟“有媒体信息但解不出画面”。
    if (emitWidthOnOpen) {
      emitPlaying(true);
      _width.add(1920);
    }
  }

  @override
  Future<void> playOrPause() async {
    playOrPauseCalls++;
    emitPlaying(!_isPlaying);
  }

  @override
  Future<void> stop() async => emitPlaying(false);

  @override
  Future<void> seek(Duration position) async {
    _position.add(position);
  }

  @override
  Future<void> setRate(double value) async => rate = value;

  @override
  Future<void> setVolume(double value) async => volume = value;

  @override
  Future<void> setHardwareDecoding(bool enabled) async {
    hardwareDecoding = enabled;
  }

  @override
  Future<ShaderApplyResult> setShaderQuality(
    ShaderQuality quality, {
    ShaderStyle style = ShaderStyle.anime,
  }) async {
    if (quality == ShaderQuality.rtxVsr && failRtx) {
      throw StateError('驱动没有开启超分');
    }
    shaderQuality = quality;
    shaderStyle = style;
    return ShaderApplyResult(
      quality: quality,
      shaderCount: quality == ShaderQuality.off ? 0 : 3,
      style: style,
      rtx: quality == ShaderQuality.rtxVsr,
    );
  }

  @override
  Future<void> setFullscreenScaling(bool enabled) async {
    fullscreenScaling = enabled;
  }

  @override
  Future<void> setAudioTrack(int? id) async => audioTrack = id;

  @override
  Future<void> setSubtitleTrack(int? id) async => subtitleTrack = id;

  @override
  Future<PlayerDiagnostics> readDiagnostics() async {
    return PlayerDiagnostics(
      mpvVersion: 'mpv v0.36.0-test',
      hardwareDecoder: 'd3d11va-copy',
      width: 1920,
      height: 1080,
      pixelFormat: 'nv12',
      videoFps: '24',
      containerFps: '24',
      droppedFrames: 0,
      shaderCount: shaderQuality == ShaderQuality.off ? 0 : 3,
      containerFormat: 'matroska,webm',
      fileSizeBytes: 734003200,
      videoCodec: 'h264',
      videoBitrate: 4200000,
      audioCodec: 'aac',
      audioBitrate: 192000,
      audioChannels: '2',
      audioSampleRate: '48000',
      colorPrimaries: 'bt.709',
      colorGamma: 'bt.1886',
      outputWidth: 1920,
      outputHeight: 1080,
      displayFps: '60',
      audioTracks: const <PlayerTrack>[
        PlayerTrack(
          id: 1,
          type: 'audio',
          title: '日语',
          language: 'jpn',
          codec: 'aac',
          selected: true,
        ),
      ],
      subtitleTracks: const <PlayerTrack>[
        PlayerTrack(
          id: 2,
          type: 'sub',
          title: '简体中文',
          language: 'chi',
          codec: 'ass',
          selected: false,
        ),
      ],
      shaderFiles: shaderQuality == ShaderQuality.off
          ? const <String>[]
          : const <String>['clamp.glsl', 'restore.glsl', 'upscale.glsl'],
    );
  }

  @override
  Future<Uint8List?> takeScreenshotPng() async => Uint8List(0);

  @override
  Future<void> dispose() async {
    disposed = true;
    await _playing.close();
    await _position.close();
    await _duration.close();
    await _buffer.close();
    await _buffering.close();
    await _error.close();
    await _width.close();
  }
}

class _FakeDanmakuRepository extends DanmakuRepository {
  _FakeDanmakuRepository() : super(client: const LocalApiClient(port: 0));

  static const DanmakuAnime _anime = DanmakuAnime(
    source: 'bilibili',
    id: '445',
    title: '测试番剧',
    subtitle: '2013',
    coverUrl: '',
    year: '2013',
    episodeCount: 2,
  );

  static const List<DanmakuEpisode> _episodes = <DanmakuEpisode>[
    DanmakuEpisode(
      index: 1,
      title: '第 1 集 · 漂流',
      id: 'cid-1',
      durationSeconds: 1420,
    ),
    DanmakuEpisode(
      index: 2,
      title: '第 2 集 · 起始',
      id: 'cid-2',
      durationSeconds: 1420,
    ),
  ];

  @override
  Future<List<DanmakuSourceInfo>> sources() async {
    return const <DanmakuSourceInfo>[
      DanmakuSourceInfo(id: 'bilibili', name: 'B站', enabled: true, message: ''),
      DanmakuSourceInfo(
        id: 'dandan',
        name: '弹弹play',
        enabled: false,
        message: '测试环境未配置',
      ),
    ];
  }

  @override
  Future<List<DanmakuAnime>> search({
    required String source,
    required String keyword,
  }) async {
    return const <DanmakuAnime>[_anime];
  }

  @override
  Future<DanmakuMatch> match({
    required String source,
    required int bangumiId,
    required String title,
    required String airDate,
    required int episode,
  }) async {
    return DanmakuMatch(
      source: source,
      anime: _anime,
      episodes: _episodes,
      matchedEpisodeIndex: (episode - 1).clamp(0, _episodes.length - 1),
      message: '',
    );
  }

  @override
  Future<DanmakuMatch> matchByAnime({
    required String source,
    required String animeId,
    required int episode,
  }) async {
    return match(
      source: source,
      bangumiId: 0,
      title: '',
      airDate: '',
      episode: episode,
    );
  }

  @override
  Future<List<DanmakuEpisode>> episodes({
    required String source,
    required String animeId,
  }) async {
    return _episodes;
  }

  @override
  Future<List<DanmakuComment>> comments({
    required String source,
    required String episodeId,
  }) async {
    return const <DanmakuComment>[
      DanmakuComment(time: 0.5, mode: 1, color: 0xFFFFFF, content: '第一条'),
      DanmakuComment(time: 1.0, mode: 5, color: 0xFFAA00, content: '顶部'),
    ];
  }
}

class _FakeTheaterWindow implements TheaterWindow {
  bool _fullscreen = false;

  @override
  bool get isFullscreen => _fullscreen;

  @override
  Future<void> setFullscreen(bool value) async => _fullscreen = value;
}

const PlaybackSession _session = PlaybackSession(
  seriesTitle: '测试番剧',
  episodes: <PlaybackEpisode>[
    PlaybackEpisode(
      index: 1,
      title: '第一话',
      sources: <PlaybackSource>[
        PlaybackSource(
          label: '测试源',
          quality: '1080p',
          url: 'http://test/1.m3u8',
        ),
      ],
    ),
    PlaybackEpisode(
      index: 2,
      title: '第二话',
      sources: <PlaybackSource>[
        PlaybackSource(
          label: '测试源',
          quality: '1080p',
          url: 'http://test/2.m3u8',
        ),
      ],
    ),
  ],
  danmakuAvailable: false,
  danmakuDisabledReason: '弹幕服务未配置',
);

Future<_FakePlayerEngine> _pumpTheater(
  WidgetTester tester, {
  bool emitWidthOnOpen = true,
  bool rtxAvailable = false,
  String? contentType,
  Size viewSize = const Size(1600, 900),
}) async {
  tester.view.physicalSize = viewSize;
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);

  final session = contentType == null
      ? _session
      : PlaybackSession(
          seriesTitle: _session.seriesTitle,
          contentType: contentType,
          episodes: _session.episodes,
          danmakuAvailable: _session.danmakuAvailable,
          danmakuDisabledReason: _session.danmakuDisabledReason,
        );
  final engine = _FakePlayerEngine()..emitWidthOnOpen = emitWidthOnOpen;
  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        playerEngineFactoryProvider.overrideWithValue(() => engine),
        danmakuRepositoryProvider.overrideWithValue(_FakeDanmakuRepository()),
        rtxVsrSupportProvider.overrideWith((ref) => rtxAvailable),
      ],
      child: MaterialApp(
        theme: buildAtsumeTheme(AtsumePalette.light),
        home: TheaterPage(session: session, window: _FakeTheaterWindow()),
      ),
    ),
  );
  await tester.pump();
  await tester.pump(const Duration(milliseconds: 50));
  return engine;
}

Future<void> _disposeTheater(WidgetTester tester) async {
  await tester.pumpWidget(const SizedBox());
  await tester.pump();
}

void main() {
  testWidgets('剧场显示剧名与当前集', (tester) async {
    await _pumpTheater(tester);

    expect(find.text('测试番剧'), findsOneWidget);
    expect(find.textContaining('第 01 集'), findsWidgets);
    expect(find.byTooltip('选集'), findsOneWidget);

    await _disposeTheater(tester);
  });

  testWidgets('上一集、暂停、下一集按逻辑顺序排列', (tester) async {
    await _pumpTheater(tester);

    final previousX = tester.getCenter(find.byTooltip('上一集')).dx;
    final playX = tester
        .getCenter(
          find.byTooltip('暂停').evaluate().isNotEmpty
              ? find.byTooltip('暂停')
              : find.byTooltip('播放'),
        )
        .dx;
    final nextX = tester.getCenter(find.byTooltip('下一集')).dx;

    expect(previousX, lessThan(playX));
    expect(playX, lessThan(nextX));

    await _disposeTheater(tester);
  });

  testWidgets('点击播放按钮调用引擎', (tester) async {
    final engine = await _pumpTheater(tester);

    await tester.tap(find.byTooltip('暂停'));
    await tester.pump();

    expect(engine.playOrPauseCalls, 1);
    expect(find.byTooltip('播放'), findsWidgets);
    expect(find.byKey(const Key('theater-center-play')), findsOneWidget);

    await _disposeTheater(tester);
  });

  testWidgets('设置面板可打开并切换硬解', (tester) async {
    final engine = await _pumpTheater(tester);

    await tester.tap(find.byTooltip('播放设置').first);
    await tester.pumpAndSettle();

    expect(find.text('播放设置'), findsOneWidget);
    expect(find.text('视频信息'), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey<String>('hardware-off')));
    await tester.pump();

    expect(engine.hardwareDecoding, isFalse);

    await _disposeTheater(tester);
  });

  testWidgets('选集面板可以切换集数', (tester) async {
    final engine = await _pumpTheater(tester);

    await tester.tap(find.byTooltip('选集'));
    await tester.pumpAndSettle();
    expect(find.text('共 2 集 · 已看 0 集'), findsOneWidget);

    await tester.tap(find.text('02'));
    await tester.pumpAndSettle();

    expect(engine.openedUrls.last, 'http://test/2.m3u8');
    expect(find.textContaining('第 02 集'), findsWidgets);

    await _disposeTheater(tester);
  });

  testWidgets('设置面板可以切换超分档位', (tester) async {
    final engine = await _pumpTheater(tester);

    // 默认档位是均衡，开播后自动应用。
    expect(engine.shaderQuality, ShaderQuality.balanced);

    await tester.tap(find.byTooltip('播放设置'));
    await tester.pumpAndSettle();
    expect(find.textContaining('已开启 · 均衡'), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey<String>('shader-off')));
    await tester.pumpAndSettle();
    expect(engine.shaderQuality, ShaderQuality.off);

    await tester.tap(find.byKey(const ValueKey<String>('shader-high')));
    await tester.pumpAndSettle();
    expect(engine.shaderQuality, ShaderQuality.high);

    await _disposeTheater(tester);
  });

  testWidgets('设置面板展示视频信息和轨道', (tester) async {
    await _pumpTheater(tester);

    await tester.tap(find.byTooltip('播放设置').first);
    await tester.pumpAndSettle();

    expect(find.text('视频信息'), findsOneWidget);
    expect(find.textContaining('1920×1080'), findsWidgets);
    expect(find.textContaining('4.2 Mbps'), findsOneWidget);
    expect(find.text('1 音轨 · 1 字幕'), findsOneWidget);
    expect(find.textContaining('简体中文'), findsOneWidget);

    await _disposeTheater(tester);
  });

  testWidgets('全屏时通知引擎启用高质量缩放', (tester) async {
    final engine = await _pumpTheater(tester);

    await tester.tap(find.byTooltip('全屏'));
    await tester.pumpAndSettle();

    expect(engine.fullscreenScaling, isTrue);

    await _disposeTheater(tester);
  });

  testWidgets('加载中显示中央转圈与等待时间', (tester) async {
    await _pumpTheater(tester, emitWidthOnOpen: false);

    expect(find.byKey(const Key('theater-loading')), findsOneWidget);
    expect(find.text('正在加载视频'), findsOneWidget);
    expect(find.textContaining('已等待 0 秒'), findsOneWidget);

    await _disposeTheater(tester);
  });

  testWidgets('加载超过 15 秒给出失败原因和重试按钮', (tester) async {
    final engine = await _pumpTheater(tester, emitWidthOnOpen: false);

    await tester.pump(const Duration(seconds: 16));

    expect(find.byKey(const Key('theater-load-error')), findsOneWidget);
    expect(find.text('视频没能加载出来'), findsOneWidget);
    expect(find.textContaining('15 秒'), findsOneWidget);

    engine.emitWidthOnOpen = true;
    await tester.tap(find.text('重试'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));

    expect(engine.openedUrls.length, 2);
    expect(find.byKey(const Key('theater-load-error')), findsNothing);

    await _disposeTheater(tester);
  });

  testWidgets('底栏音量按钮可以静音并恢复', (tester) async {
    final engine = await _pumpTheater(tester);

    await tester.tap(find.byTooltip('静音'));
    await tester.pump();

    expect(engine.volume, 0);
    expect(find.byTooltip('取消静音'), findsOneWidget);

    await tester.tap(find.byTooltip('取消静音'));
    await tester.pump();

    expect(engine.volume, 100);

    await _disposeTheater(tester);
  });

  testWidgets('悬停音量按钮出现竖向滑杆', (tester) async {
    final engine = await _pumpTheater(tester);
    final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
    await mouse.addPointer();
    await mouse.moveTo(tester.getCenter(find.byTooltip('静音')));
    await tester.pump(const Duration(milliseconds: 80));

    final panel = find.byKey(const Key('volume-panel'));
    expect(panel, findsOneWidget);
    // Overlay 会给子节点整屏紧约束；面板必须保持小块，不能被拉成整屏黑块。
    final panelSize = tester.getSize(panel);
    expect(panelSize.width, 52);
    expect(panelSize.height, lessThan(200));
    // 面板应该贴在音量键上方，而不是停在 Overlay 左上角。
    expect(
      tester.getRect(panel).bottom,
      lessThan(tester.getRect(find.byTooltip('静音')).top),
    );

    final rect = tester.getRect(find.byKey(const Key('volume-slider')));
    await tester.tapAt(Offset(rect.center.dx, rect.top + 8));
    await tester.pump();

    expect(engine.volume, greaterThan(60));

    await mouse.removePointer();
    await _disposeTheater(tester);
  });

  testWidgets('弹幕源弹窗可以搜索并切换分集', (tester) async {
    await _pumpTheater(tester);

    await tester.tap(find.byTooltip('弹幕设置'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('搜索分集…'));
    await tester.pumpAndSettle();
    expect(find.text('选择弹幕源'), findsOneWidget);

    await tester.enterText(find.byType(TextField).first, '测试');
    await tester.tap(find.text('搜索'));
    await tester.pumpAndSettle();
    expect(find.text('匹配到的番剧'), findsOneWidget);

    await tester.tap(find.text('测试番剧').last);
    await tester.pumpAndSettle();
    expect(find.text('选择分集'), findsOneWidget);

    await tester.tap(find.textContaining('漂流').last);
    await tester.pumpAndSettle();
    expect(find.text('选择弹幕源'), findsNothing);

    await _disposeTheater(tester);
  });

  testWidgets('弹幕设置面板可以关闭弹幕并调整显示参数', (tester) async {
    await _pumpTheater(tester);

    await tester.tap(find.byTooltip('弹幕设置'));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('danmaku-settings-panel')), findsOneWidget);
    expect(find.text('弹幕设置'), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey<String>('danmaku-enabled')));
    await tester.pump();
    final control = tester.widget<TheaterDanmakuControl>(
      find.byType(TheaterDanmakuControl),
    );
    expect(control.danmaku.enabled, isFalse);

    // 透明度滑杆拉到最右后，面板上的百分比要跟着更新。
    await tester.drag(
      find.byKey(const ValueKey<String>('danmaku-opacity')),
      const Offset(200, 0),
    );
    await tester.pump();
    expect(find.text('100%'), findsOneWidget);
    expect(control.danmaku.opacity, 1);

    // 类型胶囊直接控制对应弹幕是否显示。
    await tester.tap(find.text('顶部'));
    await tester.pump();
    expect(control.danmaku.hideTop, isTrue);

    // 点面板外面关闭，控件恢复自动隐藏。
    await tester.tapAt(const Offset(12, 12));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('danmaku-settings-panel')), findsNothing);

    await _disposeTheater(tester);
  });

  testWidgets('窄窗口里弹幕面板不超出屏幕', (tester) async {
    await _pumpTheater(tester, viewSize: const Size(1024, 620));

    await tester.tap(find.byTooltip('弹幕设置'));
    await tester.pumpAndSettle();

    final panel = find.byKey(const Key('danmaku-settings-panel'));
    expect(panel, findsOneWidget);
    // 面板顶部不能跑到窗口外，底部要给底栏留位置。
    final rect = tester.getRect(panel);
    expect(rect.top, greaterThanOrEqualTo(0));
    expect(rect.bottom, lessThanOrEqualTo(620));
    expect(tester.takeException(), isNull);

    await _disposeTheater(tester);
  });

  testWidgets('暂停时画面中央出现播放大按钮', (tester) async {
    final engine = await _pumpTheater(tester);
    engine.emitPlaying(false);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));

    expect(find.byKey(const Key('theater-center-play')), findsOneWidget);

    await tester.tap(find.byKey(const Key('theater-center-play')));
    await tester.pump();

    expect(engine.playOrPauseCalls, 1);

    await _disposeTheater(tester);
  });

  testWidgets('倍速菜单可以切换速度', (tester) async {
    final engine = await _pumpTheater(tester);

    await tester.tap(find.text('1×'));
    await tester.pump();
    expect(find.text('播放速度'), findsOneWidget);

    await tester.tap(find.text('1.5×'));
    await tester.pump();

    expect(engine.rate, 1.5);

    await _disposeTheater(tester);
  });

  testWidgets('菜单支持方向键选择', (tester) async {
    final engine = await _pumpTheater(tester);

    await tester.tap(find.text('1×'));
    await tester.pump();
    await tester.sendKeyEvent(LogicalKeyboardKey.arrowDown);
    await tester.pump();
    await tester.sendKeyEvent(LogicalKeyboardKey.enter);
    await tester.pump();

    expect(engine.rate, 1.25);

    await _disposeTheater(tester);
  });

  testWidgets('空格切换播放', (tester) async {
    final engine = await _pumpTheater(tester);

    await tester.sendKeyEvent(LogicalKeyboardKey.space);
    await tester.pump();

    expect(engine.playOrPauseCalls, 1);

    await _disposeTheater(tester);
  });

  testWidgets('没有 RTX 时 VSR 菜单项置灰并标注不可用', (tester) async {
    await _pumpTheater(tester);

    await tester.tap(find.byTooltip('画质与超分'));
    await tester.pump();

    expect(find.text('RTX VSR（不可用）'), findsOneWidget);

    await _disposeTheater(tester);
  });

  testWidgets('VSR 实测失败时回退到真人均衡档', (tester) async {
    final engine = await _pumpTheater(tester, rtxAvailable: true);
    engine.failRtx = true;

    await tester.tap(find.byTooltip('画质与超分'));
    await tester.pump();
    await tester.tap(find.text('RTX VSR'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));

    expect(engine.shaderQuality, ShaderQuality.balanced);
    expect(engine.shaderStyle, ShaderStyle.liveAction);

    await _disposeTheater(tester);
  });

  testWidgets('播放设置里可以强制切换超分风格', (tester) async {
    final engine = await _pumpTheater(tester);

    await tester.tap(find.byTooltip('播放设置'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('真人').last);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));

    expect(engine.shaderStyle, ShaderStyle.liveAction);

    await _disposeTheater(tester);
  });

  testWidgets('VSR 运行期失败会提示原因并回退真人均衡档', (tester) async {
    final engine = await _pumpTheater(tester, rtxAvailable: true);

    await tester.tap(find.byTooltip('画质与超分'));
    await tester.pump();
    await tester.tap(find.text('RTX VSR'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));
    expect(engine.shaderQuality, ShaderQuality.rtxVsr);

    engine.emitShaderFailure(
      'Failed to enable NVIDIA RTX Super Resolution: Unsupported',
    );
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));

    expect(engine.shaderQuality, ShaderQuality.balanced);
    expect(engine.shaderStyle, ShaderStyle.liveAction);
    expect(find.textContaining('RTX VSR 没有生效'), findsOneWidget);

    await _disposeTheater(tester);
  });

  testWidgets('动漫内容时 RTX VSR 置灰并标注动漫不适用', (tester) async {
    await _pumpTheater(tester, rtxAvailable: true, contentType: 'anime');

    await tester.tap(find.byTooltip('画质与超分'));
    await tester.pump();

    expect(find.text('RTX VSR（动漫不适用）'), findsOneWidget);
    expect(find.textContaining('更适合实拍'), findsOneWidget);

    await _disposeTheater(tester);
  });

  testWidgets('因窗口没有放大空间失败时不永久置灰 VSR', (tester) async {
    final engine = await _pumpTheater(tester, rtxAvailable: true);

    await tester.tap(find.byTooltip('画质与超分'));
    await tester.pump();
    await tester.tap(find.text('RTX VSR'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));

    engine.emitShaderFailure(
      '当前画面渲染尺寸 1600x900 不比视频 1920x1080 大，RTX VSR 没有放大空间。',
    );
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));

    expect(engine.shaderQuality, ShaderQuality.balanced);

    await tester.tap(find.byTooltip('画质与超分'));
    await tester.pump();
    expect(find.text('RTX VSR'), findsOneWidget);
    expect(find.text('RTX VSR（不可用）'), findsNothing);

    await _disposeTheater(tester);
  });

  testWidgets('菜单打开时控件不会自动隐藏', (tester) async {
    await _pumpTheater(tester);

    await tester.tap(find.byTooltip('画质与超分'));
    await tester.pump();
    // 超过默认 2.4 秒隐藏时间；菜单还开着时控件应保持可见。
    await tester.pump(const Duration(seconds: 3));

    final opacity = tester.widget<AnimatedOpacity>(
      find
          .ancestor(
            of: find.byTooltip('播放设置'),
            matching: find.byWidgetPredicate(
              (widget) =>
                  widget is AnimatedOpacity &&
                  widget.duration == const Duration(milliseconds: 220),
            ),
          )
          .first,
    );
    expect(opacity.opacity, 1);

    await _disposeTheater(tester);
  });
}
