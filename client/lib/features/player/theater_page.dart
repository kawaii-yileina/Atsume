import 'dart:async';

import 'package:flutter/services.dart' show KeyDownEvent, LogicalKeyboardKey;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/player/player_engine.dart';
import '../../core/player/player_engine_provider.dart';
import '../../core/player/rtx_vsr_support.dart';
import '../../core/settings/app_settings.dart';
import '../../design/tokens.dart';
import 'controller/playback_controller.dart';
import 'controller/player_danmaku_controller.dart';
import 'controller/theater_chrome_controller.dart';
import 'controller/theater_window.dart';
import 'data/danmaku_repository.dart';
import 'data/watch_progress_repository.dart';
import 'model/playback_session.dart';
import 'theater_style.dart';
import 'widgets/danmaku_layer.dart';
import 'widgets/danmaku_source_dialog.dart';
import 'widgets/theater_bottom_bar.dart';
import 'widgets/theater_panels.dart';
import 'widgets/theater_stage_overlay.dart';
import 'widgets/theater_top_bar.dart';

/// 剧场播放页。
///
/// 只负责布局、交互和把数据交给 controller；播放能力全部来自 [PlayerEngine]。
class TheaterPage extends ConsumerStatefulWidget {
  const TheaterPage({
    super.key,
    required this.session,
    this.autoPlay = true,
    this.onExit,
    this.initialPanel,
    this.window,
  });

  final PlaybackSession session;
  final bool autoPlay;

  /// 开发期直达剧场时没有上一页，用它处理返回。
  final VoidCallback? onExit;

  /// 开发期直接打开某个侧栏，便于截图和回归。
  final TheaterPanel? initialPanel;

  /// 窗口能力，测试时可以换成假实现。
  final TheaterWindow? window;

  @override
  ConsumerState<TheaterPage> createState() => _TheaterPageState();
}

class _TheaterPageState extends ConsumerState<TheaterPage> {
  late final PlayerEngine _engine;
  late final PlaybackController _playback;
  late final PlayerDanmakuController _danmaku;
  late final TheaterChromeController _chrome;
  late final Widget _videoSurface;
  late final TheaterWindow _window;
  WatchProgressReporter? _progressReporter;

  bool _fullscreen = false;
  bool _started = false;
  int _lastDanmakuEpisode = -1;

  @override
  void initState() {
    super.initState();
    _window = widget.window ?? NativeTheaterWindow();
    _engine = ref.read(playerEngineFactoryProvider)();
    final settings = ref.read(appSettingsProvider);
    _playback = PlaybackController(
      engine: _engine,
      session: widget.session,
      initialQuality: settings.defaultShaderQuality,
      initialStyle: settings.autoShaderStyle
          ? ShaderStyle.auto
          : settings.forcedShaderStyle,
    );
    _danmaku = PlayerDanmakuController(
      repository: ref.read(danmakuRepositoryProvider),
      session: widget.session,
    );
    _chrome = TheaterChromeController();
    if (widget.initialPanel != null) {
      _chrome.openPanel(widget.initialPanel!);
    }
    _videoSurface = _engine.buildVideoSurface();
    _playback.addListener(_syncChrome);
    _playback.addListener(_syncDanmakuEpisode);
    if (widget.session.tracksProgress) {
      _progressReporter = WatchProgressReporter(
        repository: ref.read(watchProgressRepositoryProvider),
        contentType: widget.session.contentType,
        contentKey: widget.session.contentKey,
        title: widget.session.seriesTitle,
        coverUrl: widget.session.coverUrl,
        detailUrl: widget.session.detailUrl,
        sourceName: widget.session.sourceName,
      );
      _playback.addListener(_reportProgress);
    }
    unawaited(_start());
    _restoreFullscreenState();
    unawaited(_playback.setFullscreenScaling(_window.isFullscreen));
    unawaited(_probeRtxSupport());
  }

  /// 系统预检 RTX 显卡；结果回来后再决定菜单里 VSR 是否可选。
  Future<void> _probeRtxSupport() async {
    try {
      final available = await ref.read(rtxVsrSupportProvider.future);
      if (mounted) {
        _playback.setRtxVsrAvailability(available);
      }
    } catch (_) {
      if (mounted) {
        _playback.setRtxVsrAvailability(false);
      }
    }
  }

  Future<void> _start() async {
    if (_started) {
      return;
    }
    _started = true;
    await _playback.start();
    if (!mounted) {
      return;
    }
    _lastDanmakuEpisode = _playback.episodeIndex;
    unawaited(_danmaku.start());
    if (!widget.autoPlay && mounted) {
      await _playback.playOrPause();
    }
  }

  void _restoreFullscreenState() {
    _fullscreen = _window.isFullscreen;
  }

  void _syncChrome() {
    _chrome.setPlaying(_playback.playing);
    _chrome.setError(_playback.error != null);
    _chrome.setLoading(_playback.loading || _playback.buffering);
  }

  /// 选集面板直接调用 PlaybackController，弹幕层需要在这里跟上集数变化。
  void _syncDanmakuEpisode() {
    final index = _playback.episodeIndex;
    if (index == _lastDanmakuEpisode) {
      return;
    }
    _lastDanmakuEpisode = index;
    unawaited(_danmaku.onEpisodeChanged(index));
  }

  Future<void> _openDanmakuSource() async {
    await showDialog<void>(
      context: context,
      barrierColor: const Color(0x66000000),
      builder: (context) => DanmakuSourceDialog(
        controller: _danmaku,
        initialKeyword: widget.session.seriesTitle,
      ),
    );
  }

  /// 播放位置变化时按节流写观看进度。
  void _reportProgress() {
    final reporter = _progressReporter;
    if (reporter == null) {
      return;
    }
    final episode = _playback.episode;
    reporter.onTick(
      episodeIndex: episode.index,
      episodeTitle: episode.title.isNotEmpty ? episode.title : episode.label,
      episodeSourceUrl: episode.pageUrl,
      position: _playback.position,
      duration: _playback.duration,
    );
  }

  void _flushProgress() {
    final reporter = _progressReporter;
    if (reporter == null) {
      return;
    }
    final episode = _playback.episode;
    unawaited(
      reporter.flush(
        episodeIndex: episode.index,
        episodeTitle: episode.title.isNotEmpty ? episode.title : episode.label,
        episodeSourceUrl: episode.pageUrl,
        position: _playback.position,
        duration: _playback.duration,
      ),
    );
  }

  void _openSettingsPanel() {
    unawaited(_playback.refreshDiagnostics());
    _chrome.togglePanel(TheaterPanel.settings);
  }

  void _onStageTap() {
    _chrome.wake();
    if (_chrome.panelOpen) {
      _chrome.closePanel();
      return;
    }
    // 加载和加载失败时点击画面不做播放切换，避免用户误以为已经开播。
    if (_playback.loading || _playback.loadFailed) {
      return;
    }
    unawaited(_playback.playOrPause());
  }

  void _toggleFullscreen() {
    final next = !_window.isFullscreen;
    unawaited(_window.setFullscreen(next));
    unawaited(_playback.setFullscreenScaling(next));
    if (mounted) {
      setState(() => _fullscreen = next);
    }
  }

  Future<void> _exit() async {
    // 退出前把当前进度落一次，避免最后几秒丢失。
    _flushProgress();
    if (_window.isFullscreen) {
      await _window.setFullscreen(false);
    }
    if (!mounted) {
      return;
    }
    if (widget.onExit != null) {
      widget.onExit!();
      return;
    }
    final navigator = Navigator.of(context);
    if (navigator.canPop()) {
      navigator.pop();
    }
  }

  KeyEventResult _onKey(FocusNode node, KeyEvent event) {
    if (event is! KeyDownEvent) {
      return KeyEventResult.ignored;
    }
    _chrome.wake();

    final key = event.logicalKey;
    if (key == LogicalKeyboardKey.space) {
      unawaited(_playback.playOrPause());
      return KeyEventResult.handled;
    }
    if (key == LogicalKeyboardKey.arrowLeft) {
      unawaited(_playback.seekBy(const Duration(seconds: -5)));
      return KeyEventResult.handled;
    }
    if (key == LogicalKeyboardKey.arrowRight) {
      unawaited(_playback.seekBy(const Duration(seconds: 5)));
      return KeyEventResult.handled;
    }
    if (key == LogicalKeyboardKey.arrowUp) {
      unawaited(_playback.setVolume((_playback.volume + 5).clamp(0, 100)));
      return KeyEventResult.handled;
    }
    if (key == LogicalKeyboardKey.arrowDown) {
      unawaited(_playback.setVolume((_playback.volume - 5).clamp(0, 100)));
      return KeyEventResult.handled;
    }
    if (key == LogicalKeyboardKey.keyF) {
      _toggleFullscreen();
      return KeyEventResult.handled;
    }
    if (key == LogicalKeyboardKey.escape) {
      if (_chrome.panelOpen) {
        _chrome.closePanel();
      } else if (_fullscreen) {
        _toggleFullscreen();
      } else {
        unawaited(_exit());
      }
      return KeyEventResult.handled;
    }
    return KeyEventResult.ignored;
  }

  @override
  void dispose() {
    _flushProgress();
    _progressReporter?.dispose();
    if (_progressReporter != null) {
      _playback.removeListener(_reportProgress);
    }
    _playback.removeListener(_syncChrome);
    _playback.removeListener(_syncDanmakuEpisode);
    _playback.dispose();
    _danmaku.dispose();
    _chrome.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: TheaterColors.background,
      body: TheaterChromeScope(
        controller: _chrome,
        child: Focus(
          autofocus: true,
          onKeyEvent: _onKey,
          child: ListenableBuilder(
            listenable: Listenable.merge(<Listenable>[
              _playback,
              _chrome,
              _danmaku,
            ]),
            builder: (context, _) {
              final chromeVisible = _chrome.visible || _chrome.panelOpen;
              return MouseRegion(
                cursor: _chrome.cursorHidden
                    ? SystemMouseCursors.none
                    : SystemMouseCursors.basic,
                onEnter: (_) => _chrome.wake(),
                onHover: (_) => _chrome.wake(),
                child: Stack(
                  fit: StackFit.expand,
                  children: <Widget>[
                    const ColoredBox(color: Colors.black),
                    _videoSurface,
                    Positioned.fill(
                      child: GestureDetector(
                        behavior: HitTestBehavior.opaque,
                        onTap: _onStageTap,
                      ),
                    ),
                    Positioned.fill(
                      child: DanmakuLayer(
                        playback: _playback,
                        danmaku: _danmaku,
                      ),
                    ),
                    Positioned(
                      top: 0,
                      left: 0,
                      right: 0,
                      child: _ChromeVisibility(
                        visible: chromeVisible,
                        child: TheaterTopBar(
                          playback: _playback,
                          onBack: () => unawaited(_exit()),
                        ),
                      ),
                    ),
                    Positioned(
                      left: 0,
                      right: 0,
                      bottom: 0,
                      child: _ChromeVisibility(
                        visible: chromeVisible,
                        child: TheaterBottomBar(
                          playback: _playback,
                          danmaku: _danmaku,
                          isFullscreen: _fullscreen,
                          onOpenEpisodes: () =>
                              _chrome.togglePanel(TheaterPanel.episodes),
                          onOpenSettings: _openSettingsPanel,
                          onOpenDanmakuSource: () =>
                              unawaited(_openDanmakuSource()),
                          onToggleFullscreen: _toggleFullscreen,
                        ),
                      ),
                    ),
                    TheaterStageOverlay(
                      playback: _playback,
                      onRetry: () => unawaited(_playback.retry()),
                      onOpenEpisodes: () =>
                          _chrome.openPanel(TheaterPanel.episodes),
                    ),
                    if (_playback.error != null && !_playback.loadFailed)
                      Positioned(
                        left: 24,
                        right: 24,
                        top: 72,
                        child: Center(
                          child: Container(
                            constraints: const BoxConstraints(maxWidth: 720),
                            padding: const EdgeInsets.symmetric(
                              horizontal: 14,
                              vertical: 10,
                            ),
                            decoration: BoxDecoration(
                              color: const Color(0xD9140B0A),
                              borderRadius: NexusRadii.md,
                            ),
                            child: Text(
                              _playback.error!,
                              style: TheaterText.control.copyWith(
                                color: const Color(0xFFE6B3AE),
                              ),
                            ),
                          ),
                        ),
                      ),
                    TheaterPanels(
                      playback: _playback,
                      danmaku: _danmaku,
                      chrome: _chrome,
                      onOpenDanmakuSource: () =>
                          unawaited(_openDanmakuSource()),
                    ),
                  ],
                ),
              );
            },
          ),
        ),
      ),
    );
  }
}

class _ChromeVisibility extends StatelessWidget {
  const _ChromeVisibility({required this.visible, required this.child});

  final bool visible;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    return IgnorePointer(
      ignoring: !visible,
      child: AnimatedOpacity(
        opacity: visible ? 1 : 0,
        duration: const Duration(milliseconds: 220),
        curve: Curves.easeOut,
        child: child,
      ),
    );
  }
}
