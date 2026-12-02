import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/logging/app_logger.dart';
import '../../core/player/player_engine.dart';
import '../../core/player/player_engine_provider.dart';
import '../../core/player/player_source.dart';
import '../player/controller/theater_chrome_controller.dart';
import '../player/controller/theater_window.dart';
import '../player/widgets/volume_hover_control.dart';
import 'model/gallery_models.dart';
import 'widgets/gallery_detail/gallery_video_chrome.dart';

/// 直链视频播放页。
///
/// mp4 / webm / mkv 和 HLS 清单交给 libmpv，能力比 WebView2 完整：
/// 支持 HLS、可以带 Referer / User-Agent，也不依赖源站播放器脚本。
/// 控件全部叠在画面内，和剧场播放页保持一致，不占用画面外的布局。
class GalleryFileVideoPage extends ConsumerStatefulWidget {
  const GalleryFileVideoPage({
    super.key,
    required this.media,
    required this.title,
    this.sourceName = '',
    this.referer = '',
    this.window,
  });

  final GalleryMedia media;
  final String title;
  final String sourceName;

  /// 详情页地址，作为播放请求的 Referer；源站不校验时可以留空。
  final String referer;

  /// 窗口能力，测试时可以换成假实现。
  final TheaterWindow? window;

  @override
  ConsumerState<GalleryFileVideoPage> createState() =>
      _GalleryFileVideoPageState();
}

class _GalleryFileVideoPageState extends ConsumerState<GalleryFileVideoPage> {
  /// 部分 CDN 会检查 UA，和桌面浏览器保持一致。
  static const String _userAgent =
      'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/124.0 Safari/537.36';

  late final PlayerEngine _engine;
  late final Widget _videoSurface;

  /// 复用剧场的控件显隐逻辑：播放中无操作自动隐藏，暂停/加载/出错时保持可见。
  late final TheaterChromeController _chrome;

  /// 复用剧场的窗口全屏封装，避免页面直接依赖 window_manager。
  late final TheaterWindow _window;

  final List<StreamSubscription<dynamic>> _subscriptions =
      <StreamSubscription<dynamic>>[];

  bool _initialized = false;
  bool _opening = true;
  bool _playing = false;
  bool _buffering = false;
  bool _fullscreen = false;
  Duration _position = Duration.zero;
  Duration _duration = Duration.zero;
  double _volume = 100;

  /// 静音前的音量；取消静音时恢复到这里，不直接跳到 100。
  double _volumeBeforeMute = 100;

  double? _dragPositionMs;
  String? _error;

  @override
  void initState() {
    super.initState();
    _window = widget.window ?? NativeTheaterWindow();
    _fullscreen = _window.isFullscreen;
    _chrome = TheaterChromeController();
    _chrome.addListener(_onChromeChanged);
    _chrome.setLoading(true);
    _engine = ref.read(playerEngineFactoryProvider)();
    _videoSurface = _engine.buildVideoSurface();
    _subscriptions.add(
      _engine.playingStream.listen((value) {
        if (mounted) {
          setState(() => _playing = value);
        }
        _chrome.setPlaying(value);
      }),
    );
    _subscriptions.add(
      _engine.positionStream.listen((value) {
        if (mounted) {
          setState(() => _position = value);
        }
      }),
    );
    _subscriptions.add(
      _engine.durationStream.listen((value) {
        if (mounted) {
          setState(() => _duration = value);
        }
      }),
    );
    _subscriptions.add(
      _engine.bufferingStream.listen((value) {
        if (mounted) {
          setState(() => _buffering = value);
        }
        _syncChromeLoading();
      }),
    );
    _subscriptions.add(
      _engine.errorStream.listen((message) {
        _reportPlaybackError(message, null);
      }),
    );
    unawaited(_initialize());
  }

  void _onChromeChanged() {
    if (mounted) {
      setState(() {});
    }
  }

  void _syncChromeLoading() {
    _chrome.setLoading(_opening || _buffering);
  }

  Future<void> _initialize() async {
    try {
      await _engine.initialize();
      if (!mounted) {
        return;
      }
      setState(() => _initialized = true);
      await _open();
    } catch (error, stackTrace) {
      _reportPlaybackError('播放器初始化失败', error, stackTrace);
    }
  }

  Future<void> _open() async {
    if (!mounted) {
      return;
    }
    setState(() {
      _opening = true;
      _error = null;
    });
    _chrome.setError(false);
    _chrome.setLoading(true);
    _chrome.wake();
    final headers = <String, String>{
      'User-Agent': _userAgent,
      if (widget.referer.isNotEmpty) 'Referer': widget.referer,
    };
    AppLogger.instance.info(
      '打开直链视频：${widget.media.url}，类型=${widget.media.videoKind.name}，'
      'Referer=${widget.referer.isEmpty ? '无' : widget.referer}',
    );
    try {
      await _engine.open(PlayerSource(url: widget.media.url, headers: headers));
      await _engine.setVolume(_volume);
      if (mounted) {
        setState(() => _opening = false);
      }
      _syncChromeLoading();
    } catch (error, stackTrace) {
      _reportPlaybackError('无法打开视频', error, stackTrace);
    }
  }

  Future<void> _reload() async {
    AppLogger.instance.info('重新加载直链视频：${widget.media.url}');
    try {
      await _engine.stop();
    } catch (error, stackTrace) {
      // 停止失败不阻断重新打开，但要留下日志，避免只看到播放页没反应。
      AppLogger.instance.error(
        '停止视频失败：${widget.media.url}',
        error: error,
        stackTrace: stackTrace,
      );
    }
    await _open();
  }

  Future<void> _retry() async {
    if (!_initialized) {
      setState(() {
        _opening = true;
        _error = null;
      });
      await _initialize();
      return;
    }
    await _reload();
  }

  void _reportPlaybackError(
    String message,
    Object? error, [
    StackTrace? stackTrace,
  ]) {
    AppLogger.instance.error(
      '$message：${widget.media.url}',
      error: error,
      stackTrace: stackTrace,
    );
    if (!mounted) {
      return;
    }
    setState(() {
      _opening = false;
      _error = error == null ? message : '$message：$error';
    });
    _chrome.setLoading(false);
    _chrome.setError(true);
  }

  Future<void> _togglePlay() async {
    _chrome.wake();
    try {
      await _engine.playOrPause();
    } catch (error, stackTrace) {
      _reportPlaybackError('切换播放状态失败', error, stackTrace);
    }
  }

  Future<void> _seekTo(double milliseconds) async {
    _chrome.wake();
    try {
      await _engine.seek(Duration(milliseconds: milliseconds.round()));
    } catch (error, stackTrace) {
      _reportPlaybackError('跳转播放位置失败', error, stackTrace);
    }
  }

  Future<void> _setVolume(double value) async {
    _chrome.wake();
    if (value > 0.5) {
      _volumeBeforeMute = value;
    }
    setState(() => _volume = value);
    try {
      await _engine.setVolume(value);
    } catch (error, stackTrace) {
      _reportPlaybackError('调整音量失败', error, stackTrace);
    }
  }

  Future<void> _toggleMute() async {
    if (_volume > 0.5) {
      await _setVolume(0);
      return;
    }
    await _setVolume(_volumeBeforeMute > 0.5 ? _volumeBeforeMute : 100);
  }

  Future<void> _toggleFullscreen() async {
    _chrome.wake();
    final next = !_fullscreen;
    try {
      await _window.setFullscreen(next);
      if (mounted) {
        setState(() => _fullscreen = next);
      }
    } catch (error, stackTrace) {
      AppLogger.instance.error(
        '切换全屏失败：${widget.media.url}',
        error: error,
        stackTrace: stackTrace,
      );
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('切换全屏失败，可以重试'), width: 300),
        );
      }
    }
  }

  Future<void> _copyUrl() async {
    await Clipboard.setData(ClipboardData(text: widget.media.url));
    if (!mounted) {
      return;
    }
    ScaffoldMessenger.of(context)
        .showSnackBar(const SnackBar(content: Text('视频地址已复制'), width: 260));
  }

  @override
  void dispose() {
    // 从图集播放页退出时恢复窗口，避免用户回到主界面后仍停在无边框全屏。
    if (_fullscreen) {
      unawaited(_window.setFullscreen(false));
    }
    _chrome.removeListener(_onChromeChanged);
    _chrome.dispose();
    for (final subscription in _subscriptions) {
      unawaited(subscription.cancel());
    }
    unawaited(_engine.dispose());
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Colors.black,
      body: MouseRegion(
        cursor: _chrome.cursorHidden
            ? SystemMouseCursors.none
            : SystemMouseCursors.basic,
        onEnter: (_) => _chrome.wake(),
        onHover: (_) => _chrome.wake(),
        child: Stack(
          fit: StackFit.expand,
          children: <Widget>[
            const ColoredBox(color: Colors.black),
            if (_initialized) _videoSurface,
            // 点击画面切换播放/暂停；放在控件层下面，不挡按钮。
            Positioned.fill(
              child: GestureDetector(
                behavior: HitTestBehavior.opaque,
                onTap: () {
                  if (_error == null) {
                    unawaited(_togglePlay());
                  }
                },
              ),
            ),
            if ((_opening || _buffering) && _error == null)
              const Center(
                child: SizedBox(
                  width: 26,
                  height: 26,
                  child: CircularProgressIndicator(
                    strokeWidth: 1.6,
                    color: Colors.white70,
                  ),
                ),
              ),
            if (_error != null)
              GalleryVideoError(
                message: _error!,
                onCopy: _copyUrl,
                onRetry: _retry,
              ),
            if (_error == null)
              Positioned(
                left: 0,
                right: 0,
                bottom: 0,
                child: AnimatedOpacity(
                  opacity: _chrome.visible ? 1 : 0,
                  duration: const Duration(milliseconds: 180),
                  curve: Curves.easeOut,
                  child: IgnorePointer(
                    ignoring: !_chrome.visible,
                    child: _buildControls(),
                  ),
                ),
              ),
            // 顶栏也叠在画面上，播放时和底栏一起淡出，不占用画面外的空间。
            Positioned(
              top: 0,
              left: 0,
              right: 0,
              child: AnimatedOpacity(
                opacity: _chrome.visible ? 1 : 0,
                duration: const Duration(milliseconds: 180),
                curve: Curves.easeOut,
                child: IgnorePointer(
                  ignoring: !_chrome.visible,
                  child: GalleryVideoTopBar(
                    overlay: true,
                    title: widget.title,
                    sourceName: widget.sourceName,
                    onBack: () => Navigator.of(context).pop(),
                    onCopy: _copyUrl,
                    onReload: _initialized ? _reload : _retry,
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildControls() {
    final durationMs = _duration.inMilliseconds;
    final max = durationMs <= 0 ? 1.0 : durationMs.toDouble();
    final current =
        (_dragPositionMs ??
                _position.inMilliseconds.clamp(0, max.round()).toDouble())
            .clamp(0.0, max);

    return Container(
      padding: const EdgeInsets.fromLTRB(16, 64, 16, 12),
      decoration: const BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.bottomCenter,
          end: Alignment.topCenter,
          colors: <Color>[Color(0xF708090B), Color(0x0008090B)],
          stops: <double>[0, 1],
        ),
      ),
      child: Row(
        children: <Widget>[
          IconButton(
            onPressed: _error == null ? _togglePlay : null,
            tooltip: _playing ? '暂停' : '播放',
            icon: Icon(_playing ? Icons.pause : Icons.play_arrow),
            color: Colors.white,
            iconSize: 28,
          ),
          const SizedBox(width: 4),
          Text(
            '${_format(_position)} / ${_format(_duration)}',
            style: const TextStyle(
              color: Colors.white70,
              fontSize: 11.5,
              fontFeatures: <FontFeature>[FontFeature.tabularFigures()],
            ),
          ),
          const SizedBox(width: 14),
          Expanded(
            child: SliderTheme(
              data: const SliderThemeData(
                trackHeight: 3,
                activeTrackColor: Colors.white,
                inactiveTrackColor: Colors.white24,
                thumbColor: Colors.white,
                overlayColor: Color(0x1FFFFFFF),
                thumbShape: RoundSliderThumbShape(enabledThumbRadius: 5),
                overlayShape: RoundSliderOverlayShape(overlayRadius: 14),
              ),
              child: Slider(
                value: current,
                max: max,
                onChanged: _error == null
                    ? (value) => setState(() => _dragPositionMs = value)
                    : null,
                onChangeEnd: (value) {
                  setState(() => _dragPositionMs = null);
                  unawaited(_seekTo(value));
                },
              ),
            ),
          ),
          const SizedBox(width: 6),
          VolumeHoverControl(
            value: _volume <= 0.5 ? 0 : _volume,
            onChanged: (value) => unawaited(_setVolume(value)),
            onOpenChanged: (open) {
              _chrome.setMenuOpen(open);
              if (open) {
                _chrome.wake();
              }
            },
            trigger: IconButton(
              onPressed: () => unawaited(_toggleMute()),
              tooltip: _volume <= 0.5 ? '取消静音' : '静音',
              icon: Icon(
                _volume <= 0.5
                    ? Icons.volume_off_rounded
                    : Icons.volume_up_rounded,
              ),
              color: Colors.white,
              iconSize: 21,
            ),
          ),
          IconButton(
            onPressed: _toggleFullscreen,
            tooltip: _fullscreen ? '退出全屏' : '全屏',
            icon: Icon(
              _fullscreen
                  ? Icons.fullscreen_exit_rounded
                  : Icons.fullscreen_rounded,
            ),
            color: Colors.white,
            iconSize: 22,
          ),
        ],
      ),
    );
  }

  static String _format(Duration value) {
    final total = value.inSeconds;
    final minutes = (total ~/ 60).toString().padLeft(2, '0');
    final seconds = (total % 60).toString().padLeft(2, '0');
    return '$minutes:$seconds';
  }
}
