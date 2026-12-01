import 'dart:async';
import 'dart:typed_data';

import 'package:atsume/core/player/player_engine.dart';
import 'package:atsume/core/player/player_engine_provider.dart';
import 'package:atsume/core/player/player_source.dart';
import 'package:atsume/design/theme.dart';
import 'package:atsume/design/tokens.dart';
import 'package:atsume/features/gallery/gallery_file_video_page.dart';
import 'package:atsume/features/gallery/model/gallery_models.dart';
import 'package:atsume/features/player/controller/theater_window.dart';
import 'package:flutter/gestures.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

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

  bool _isPlaying = false;
  double volume = 100;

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

  @override
  Future<void> initialize() async {}

  @override
  Future<void> open(PlayerSource source) async {
    _duration.add(const Duration(minutes: 10));
    _isPlaying = true;
    _playing.add(true);
    _width.add(1920);
  }

  @override
  Future<void> playOrPause() async {
    _isPlaying = !_isPlaying;
    _playing.add(_isPlaying);
  }

  @override
  Future<void> stop() async {
    _isPlaying = false;
    _playing.add(false);
  }

  @override
  Future<void> seek(Duration position) async => _position.add(position);

  @override
  Future<void> setRate(double rate) async {}

  @override
  Future<void> setVolume(double value) async => volume = value;

  @override
  Future<void> setHardwareDecoding(bool enabled) async {}

  @override
  Future<ShaderApplyResult> setShaderQuality(
    ShaderQuality quality, {
    ShaderStyle style = ShaderStyle.anime,
  }) {
    throw UnimplementedError();
  }

  @override
  Future<void> setFullscreenScaling(bool enabled) async {}

  @override
  Future<void> setAudioTrack(int? id) async {}

  @override
  Future<void> setSubtitleTrack(int? id) async {}

  @override
  Future<PlayerDiagnostics> readDiagnostics() {
    throw UnimplementedError();
  }

  @override
  Future<Uint8List?> takeScreenshotPng() async => null;

  @override
  Future<void> dispose() async {
    await _playing.close();
    await _position.close();
    await _duration.close();
    await _buffer.close();
    await _buffering.close();
    await _error.close();
    await _shaderFailure.close();
    await _width.close();
  }
}

class _FakeWindow implements TheaterWindow {
  bool fullscreen = false;

  @override
  bool get isFullscreen => fullscreen;

  @override
  Future<void> setFullscreen(bool value) async => fullscreen = value;
}

void main() {
  testWidgets('控件叠在画面内，音量竖向展开，全屏按钮可以切换', (tester) async {
    tester.view.physicalSize = const Size(1280, 800);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    final engine = _FakePlayerEngine();
    final window = _FakeWindow();
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          playerEngineFactoryProvider.overrideWithValue(() => engine),
        ],
        child: MaterialApp(
          theme: buildAtsumeTheme(AtsumePalette.dark),
          home: GalleryFileVideoPage(
            media: const GalleryMedia(
              type: 'video',
              url: 'https://cdn.test/a.mp4',
            ),
            title: '示例视频',
            window: window,
          ),
        ),
      ),
    );
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 100));

    // 进度条只有一条；音量不再作为横向 Slider 平放在同一行。
    expect(find.byType(Slider), findsOneWidget);
    expect(find.byIcon(Icons.fullscreen_rounded), findsOneWidget);

    final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
    await mouse.addPointer(
      location: tester.getCenter(find.byIcon(Icons.volume_up_rounded)),
    );
    await tester.pump(const Duration(milliseconds: 60));
    expect(find.text('100%'), findsOneWidget);
    await mouse.removePointer();

    await tester.tap(find.byIcon(Icons.fullscreen_rounded));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 10));
    expect(window.fullscreen, isTrue);
    expect(find.byIcon(Icons.fullscreen_exit_rounded), findsOneWidget);

    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('静音后取消静音会恢复到静音前的音量', (tester) async {
    tester.view.physicalSize = const Size(1280, 800);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    final engine = _FakePlayerEngine();
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          playerEngineFactoryProvider.overrideWithValue(() => engine),
        ],
        child: MaterialApp(
          theme: buildAtsumeTheme(AtsumePalette.dark),
          home: GalleryFileVideoPage(
            media: const GalleryMedia(
              type: 'video',
              url: 'https://cdn.test/a.mp4',
            ),
            title: '示例视频',
            window: _FakeWindow(),
          ),
        ),
      ),
    );
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 100));

    final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
    await mouse.addPointer(
      location: tester.getCenter(find.byIcon(Icons.volume_up_rounded)),
    );
    await tester.pump(const Duration(milliseconds: 60));

    // 拖到轨道中间，音量落在 50% 左右。
    final slider = find.byKey(const Key('volume-slider'));
    await tester.tapAt(tester.getRect(slider).center);
    await tester.pump();
    final before = engine.volume;
    expect(before, greaterThan(10));
    expect(before, lessThan(90));

    await mouse.removePointer();
    await tester.tap(find.byTooltip('静音'));
    await tester.pump();
    expect(engine.volume, 0);

    await tester.tap(find.byTooltip('取消静音'));
    await tester.pump();
    expect(engine.volume, before);

    await tester.pumpWidget(const SizedBox.shrink());
  });
}
