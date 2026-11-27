import 'dart:async';

import 'package:flutter/foundation.dart';

import '../../../core/logging/app_logger.dart';
import '../../../core/player/player_engine.dart';
import '../model/playback_session.dart';

/// 剧场页的播放状态与操作。
///
/// 只依赖 [PlayerEngine]，不碰 media_kit、不碰 UI。
class PlaybackController extends ChangeNotifier {
  PlaybackController({
    required this.engine,
    required this.session,
    ShaderQuality initialQuality = ShaderQuality.balanced,
    ShaderStyle initialStyle = ShaderStyle.auto,
  }) : _shaderQuality = initialQuality,
       _shaderStyle = initialStyle,
       _episodeIndex = session.initialEpisodeIndex,
       _sourceIndex = session.initialSourceIndex;

  /// 打开视频后等待首帧的上限；超过就认为片源或网络有问题。
  static const Duration loadTimeout = Duration(seconds: 15);

  final PlayerEngine engine;
  final PlaybackSession session;

  final List<StreamSubscription<dynamic>> _subscriptions =
      <StreamSubscription<dynamic>>[];

  int _episodeIndex;
  int _sourceIndex;

  bool _playing = false;
  bool _buffering = false;
  Duration _position = Duration.zero;
  Duration _duration = Duration.zero;
  Duration _buffer = Duration.zero;

  bool _shaderBusy = false;
  bool _shaderApplied = false;
  ShaderQuality _shaderQuality = ShaderQuality.balanced;
  ShaderStyle _shaderStyle = ShaderStyle.auto;
  bool _rtxAvailable = false;
  bool _rtxBroken = false;
  bool _rtxActive = false;
  bool _fallingBackFromRtx = false;
  bool _hardwareDecoding = true;
  double _rate = 1;
  double _volume = 100;
  bool _muted = false;
  double _volumeBeforeMute = 100;

  // 加载状态：从发起打开请求开始，到真正拿到首帧为止。
  bool _loading = false;
  bool _loadFailed = false;
  bool _firstFrameSeen = false;
  int _loadTicks = 0;
  int _loadToken = 0;
  Duration _loadingElapsed = Duration.zero;
  Timer? _loadTicker;

  String? _error;
  PlayerDiagnostics? _diagnostics;
  String? _diagnosticsError;
  Timer? _diagnosticsTimer;
  bool _disposed = false;

  PlaybackEpisode get episode => session.episodes[_episodeIndex];
  int get episodeIndex => _episodeIndex;
  PlaybackSource get source =>
      episode.sources[_sourceIndex.clamp(0, episode.sources.length - 1)];

  bool get playing => _playing;
  bool get buffering => _buffering;
  Duration get position => _position;
  Duration get duration => _duration;
  Duration get buffer => _buffer;
  bool get shaderBusy => _shaderBusy;

  /// 当前超分档位；默认均衡，首次打开媒体后自动应用。
  ShaderQuality get shaderQuality => _shaderQuality;
  bool get shaderOn => _shaderQuality != ShaderQuality.off;

  /// 用户选择的风格（自动 / 动漫 / 真人）。
  ShaderStyle get shaderStyle => _shaderStyle;

  /// 实际生效的风格：自动时按内容类型判断，影视剧默认真人。
  ShaderStyle get effectiveShaderStyle {
    if (_shaderStyle != ShaderStyle.auto) {
      return _shaderStyle;
    }
    return session.contentType == 'anime'
        ? ShaderStyle.anime
        : ShaderStyle.liveAction;
  }

  /// 硬件层面是否具备 RTX VSR：系统预检通过且本次会话没有实测失败。
  bool get rtxVsrHardwareAvailable => _rtxAvailable && !_rtxBroken;

  /// 动漫内容不适合 RTX VSR：Anime4K/ArtCNN 对线条和色块更明显。
  bool get rtxVsrBlockedByAnime =>
      rtxVsrHardwareAvailable && effectiveShaderStyle == ShaderStyle.anime;

  /// RTX VSR 是否可选：硬件可用且当前内容不是动漫。
  bool get rtxVsrAvailable => rtxVsrHardwareAvailable && !rtxVsrBlockedByAnime;

  /// 当前是否真的由 RTX VSR 在放大。
  bool get rtxVsrActive => _rtxActive;

  String get shaderStyleSummary {
    if (_shaderQuality == ShaderQuality.rtxVsr) {
      return 'RTX VSR';
    }
    return effectiveShaderStyle.label;
  }

  bool get hardwareDecoding => _hardwareDecoding;
  double get rate => _rate;
  double get volume => _volume;
  bool get muted => _muted;

  /// 是否正在等待首帧。加载遮罩和超时提示都基于这个状态。
  bool get loading => _loading;

  /// 加载失败（超时、引擎报错或打不开片源），中央显示重试卡片。
  bool get loadFailed => _loadFailed;

  /// 已经等待的秒数，加载遮罩上展示给用户。
  Duration get loadingElapsed => _loadingElapsed;

  String? get error => _error;
  PlayerDiagnostics? get diagnostics => _diagnostics;
  String? get diagnosticsError => _diagnosticsError;

  bool get hasPreviousEpisode => _episodeIndex > 0;
  bool get hasNextEpisode => _episodeIndex < session.episodes.length - 1;
  bool get hasMultipleSources => episode.sources.length > 1;

  Future<void> start() async {
    _subscriptions.addAll(<StreamSubscription<dynamic>>[
      engine.playingStream.listen(_onPlaying),
      engine.positionStream.listen(_onPosition),
      engine.durationStream.listen(_onDuration),
      engine.bufferStream.listen(_onBuffer),
      engine.bufferingStream.listen(_onBuffering),
      engine.errorStream.listen(_onEngineError),
      engine.shaderFailureStream.listen(_onShaderFailure),
      engine.videoWidthStream.listen(_onVideoWidth),
    ]);

    try {
      final opened = await _openCurrent();
      if (!opened) {
        return;
      }
      await _applyShaderIfNeeded();
      await refreshDiagnostics();
      _refreshDiagnosticsLater();
    } catch (error) {
      _fail('打开失败：$error', loadFailure: true);
    }
  }

  /// 首次播放时应用默认超分档位；失败只提示，不阻塞播放。
  Future<void> _applyShaderIfNeeded() async {
    if (_shaderApplied || _shaderQuality == ShaderQuality.off) {
      return;
    }
    // 设置里可能把 VSR 存成默认档位；动漫内容自动改用 Anime4K 均衡，
    // 避免每次打开番剧都看到“已开启 VSR 但画面不如均衡”的落差。
    if (_shaderQuality == ShaderQuality.rtxVsr && rtxVsrBlockedByAnime) {
      _shaderQuality = ShaderQuality.balanced;
    }
    try {
      final result = await engine.setShaderQuality(
        _shaderQuality,
        style: effectiveShaderStyle,
      );
      _shaderQuality = result.quality;
      _shaderApplied = result.enabled;
      _rtxActive = result.rtx;
    } catch (error) {
      if (_shaderQuality == ShaderQuality.rtxVsr) {
        // 默认档位就是 VSR 时，预检可能还没回来；以实际挂载结果为准。
        // “窗口没有放大空间”是临时条件，换全屏后仍可再选，不能标记为损坏。
        _rtxBroken = !'$error'.contains('没有放大空间');
        _rtxActive = false;
        _fail(_describeRtxFailure(error));
        await _fallbackAfterRtxFailure();
        return;
      }
      _shaderQuality = ShaderQuality.off;
      _shaderApplied = false;
      _rtxActive = false;
      _fail('超分没有生效：$error');
    }
  }

  /// 系统预检结果回来后再更新菜单可用性；已经选中 VSR 的会自动回退。
  void setRtxVsrAvailability(bool available) {
    if (_rtxAvailable == available) {
      return;
    }
    AppLogger.instance.info('RTX VSR 可用性更新：${available ? '可用' : '不可用'}');
    _rtxAvailable = available;
    if (!available && _shaderQuality == ShaderQuality.rtxVsr) {
      unawaited(setShaderQuality(ShaderQuality.balanced));
    }
    notifyListeners();
  }

  /// 打开当前集。
  ///
  /// 详情页的剧集地址可能只是播放页，需要经 [PlaybackEpisode.resolveSource]
  /// 换成真正的视频直链；手动切清晰度时直接用选中的源，不再走解析。
  Future<bool> _openCurrent({bool useResolver = true}) async {
    final token = _beginLoading();
    final resolver = useResolver ? episode.resolveSource : null;
    if (resolver == null) {
      try {
        await engine.open(source.toPlayerSource());
        return token == _loadToken;
      } catch (error) {
        if (token != _loadToken) {
          return false;
        }
        _fail('打开视频失败：$error', loadFailure: true);
        return false;
      }
    }
    PlaybackSource? resolved;
    try {
      resolved = await resolver();
    } on PlaybackVerificationRequired catch (request) {
      if (token != _loadToken) {
        return false;
      }
      final verify = session.onVerificationRequired;
      if (verify == null) {
        _fail('这个来源需要人机验证，暂时无法播放。', loadFailure: true);
        return false;
      }
      final verified = await verify(request.source, request.url);
      if (token != _loadToken) {
        return false;
      }
      if (!verified) {
        _fail('需要完成人机验证后才能播放这一集。', loadFailure: true);
        return false;
      }
      try {
        resolved = await resolver();
      } on PlaybackVerificationRequired {
        if (token != _loadToken) {
          return false;
        }
        _fail('验证后仍然被站点拦截，可以回到选源重新验证。', loadFailure: true);
        return false;
      } catch (error) {
        if (token != _loadToken) {
          return false;
        }
        _fail('解析播放地址失败：$error', loadFailure: true);
        return false;
      }
    } catch (error) {
      if (token != _loadToken) {
        return false;
      }
      _fail('解析播放地址失败：$error', loadFailure: true);
      return false;
    }
    if (token != _loadToken) {
      return false;
    }
    if (resolved == null) {
      _fail(episode.unavailableReason, loadFailure: true);
      return false;
    }
    try {
      await engine.open(resolved.toPlayerSource());
      return token == _loadToken;
    } catch (error) {
      if (token != _loadToken) {
        return false;
      }
      _fail('打开视频失败：$error', loadFailure: true);
      return false;
    }
  }

  /// 开始一轮加载：重置计时并启动看门狗，返回本轮令牌。
  ///
  /// 旧一轮的解析或 open 可能在超时之后才返回，用令牌丢弃它的结果，
  /// 避免失败卡片刚出现就被迟到的响应覆盖。
  int _beginLoading() {
    final token = ++_loadToken;
    _loading = true;
    _loadFailed = false;
    _firstFrameSeen = false;
    _loadTicks = 0;
    _loadingElapsed = Duration.zero;
    _error = null;
    _startLoadTicker();
    _notify();
    return token;
  }

  void _startLoadTicker() {
    _loadTicker?.cancel();
    _loadTicker = Timer.periodic(const Duration(seconds: 1), (timer) {
      if (_disposed) {
        timer.cancel();
        return;
      }
      if (_firstFrameSeen) {
        timer.cancel();
        return;
      }
      _loadTicks++;
      _loadingElapsed = Duration(seconds: _loadTicks);
      if (_loadingElapsed >= loadTimeout) {
        timer.cancel();
        _loading = false;
        _loadFailed = true;
        _error =
            '视频加载超过 ${loadTimeout.inSeconds} 秒仍没有画面，'
            '可能是片源失效、网络不通或解码失败。';
        // 超时后主动停掉可能还挂着的网络请求，换源/重试才能干净开始。
        _loadToken++;
        unawaited(engine.stop().catchError((Object _) {}));
      }
      _notify();
    });
  }

  /// 拿到首帧，结束加载遮罩。
  void _markLoaded() {
    if (_firstFrameSeen) {
      return;
    }
    _firstFrameSeen = true;
    _loading = false;
    _loadFailed = false;
    _loadingElapsed = Duration.zero;
    _loadTicker?.cancel();
    _notify();
  }

  /// 重新打开当前集，配合加载超时卡片上的“重试”。
  Future<void> retry() async {
    if (_loading) {
      return;
    }
    _position = Duration.zero;
    _duration = Duration.zero;
    _buffer = Duration.zero;
    _error = null;
    _loadFailed = false;
    _notify();
    try {
      final opened = await _openCurrent();
      if (!opened) {
        return;
      }
      await _applyShaderIfNeeded();
      await refreshDiagnostics();
      _refreshDiagnosticsLater();
    } catch (error) {
      _fail('重新加载失败：$error', loadFailure: true);
    }
  }

  void _refreshDiagnosticsLater() {
    _diagnosticsTimer?.cancel();
    _diagnosticsTimer = Timer(const Duration(seconds: 1), () {
      if (!_disposed) {
        unawaited(refreshDiagnostics());
      }
    });
  }

  Future<void> playOrPause() async {
    try {
      await engine.playOrPause();
    } catch (error) {
      _fail('播放控制失败：$error');
    }
  }

  Future<void> seek(Duration position) async {
    final max = _duration;
    final target = position < Duration.zero
        ? Duration.zero
        : (max > Duration.zero && position > max ? max : position);
    try {
      await engine.seek(target);
    } catch (error) {
      _fail('跳转失败：$error');
    }
  }

  Future<void> seekBy(Duration delta) => seek(_position + delta);

  Future<void> setRate(double rate) async {
    try {
      await engine.setRate(rate);
      _rate = rate;
      _notify();
    } catch (error) {
      _fail('切换倍速失败：$error');
    }
  }

  Future<void> setVolume(double volume) async {
    final target = volume.clamp(0.0, 100.0);
    try {
      await engine.setVolume(target);
      _volume = target;
      if (target > 0.5) {
        _volumeBeforeMute = target;
        _muted = false;
      } else {
        _muted = true;
      }
      _notify();
    } catch (error) {
      _fail('调整音量失败：$error');
    }
  }

  /// 静音开关；恢复时回到静音前的音量，避免只剩 1% 听不见。
  Future<void> toggleMute() async {
    if (_muted || _volume <= 0.5) {
      final restore = _volumeBeforeMute <= 0.5 ? 60.0 : _volumeBeforeMute;
      await setVolume(restore);
    } else {
      _volumeBeforeMute = _volume;
      await setVolume(0);
    }
  }

  Future<void> setHardwareDecoding(bool enabled) async {
    try {
      await engine.setHardwareDecoding(enabled);
      _hardwareDecoding = enabled;
      _notify();
      await refreshDiagnostics();
    } catch (error) {
      _fail('切换硬解失败：$error');
    }
  }

  /// 切换超分档位。关闭档会立刻清空 mpv 的着色器列表。
  Future<void> setShaderQuality(ShaderQuality quality) async {
    if (_shaderBusy || quality == _shaderQuality) {
      return;
    }
    if (quality == ShaderQuality.rtxVsr && !rtxVsrAvailable) {
      _fail(
        rtxVsrBlockedByAnime
            ? '动漫内容建议使用 Anime4K 超分，RTX VSR 对线条提升不明显。'
            : 'RTX VSR 当前不可用：需要 NVIDIA RTX 显卡并开启驱动超分。',
      );
      return;
    }
    _shaderBusy = true;
    _notify();
    try {
      final result = await engine.setShaderQuality(
        quality,
        style: effectiveShaderStyle,
      );
      _shaderQuality = result.quality;
      _shaderApplied = result.enabled;
      _rtxActive = result.rtx;
      _error = null;
      await refreshDiagnostics();
    } catch (error) {
      // 引擎在编译失败时已经清空着色器，这里同步状态，避免界面显示“高清”但画面没变。
      _shaderQuality = ShaderQuality.off;
      _shaderApplied = false;
      _rtxActive = false;
      if (quality == ShaderQuality.rtxVsr) {
        // 预检只说明“有 RTX 显卡”，驱动没开超分或渲染上下文不对仍会失败；
        // 标记本次会话不可用并回退到真人均衡，保证画面还能用。
        // 只是窗口没有放大空间时保留选项，用户全屏后可以重新选择。
        _rtxBroken = !'$error'.contains('没有放大空间');
        _fail(_describeRtxFailure(error));
        await _fallbackAfterRtxFailure();
      } else {
        _fail('切换超分失败：$error');
      }
    } finally {
      _shaderBusy = false;
      _notify();
    }
  }

  /// VSR 实测失败后回退到真人均衡档，不再次触发 VSR。
  Future<void> _fallbackAfterRtxFailure() async {
    try {
      final result = await engine.setShaderQuality(
        ShaderQuality.balanced,
        style: ShaderStyle.liveAction,
      );
      _shaderQuality = result.quality;
      _shaderApplied = result.enabled;
      _rtxActive = false;
    } catch (_) {
      _shaderQuality = ShaderQuality.off;
      _shaderApplied = false;
    }
    _notify();
  }

  /// 运行期才出现的 VSR 失败（切换时没报错，后续帧被滤镜链禁用）。
  void _onShaderFailure(String message) {
    if (_disposed ||
        _shaderQuality != ShaderQuality.rtxVsr ||
        _fallingBackFromRtx) {
      return;
    }
    unawaited(_handleRtxFailure(message));
  }

  Future<void> _handleRtxFailure(String message) async {
    _fallingBackFromRtx = true;
    try {
      // 窗口缩小导致没有放大空间是临时条件，不把 VSR 永久置灰。
      _rtxBroken = !message.contains('没有放大空间');
      _rtxActive = false;
      _fail(_describeRtxFailure(message));
      await _fallbackAfterRtxFailure();
    } finally {
      _fallingBackFromRtx = false;
      _notify();
    }
  }

  /// 把 mpv/驱动的原始错误翻译成用户能照着做的提示。
  String _describeRtxFailure(Object error) {
    final text = '$error';
    final lower = text.toLowerCase();
    final String reason;
    if (lower.contains('没有放大空间')) {
      reason =
          '当前窗口或全屏尺寸不比视频大，驱动不会启动超分。'
          '请全屏播放，或换一个分辨率更低的片源后再选这一档。';
    } else if (lower.contains('mpv 不接受') || lower.contains('没有挂上')) {
      reason = '播放内核没有接受这个滤镜，可能是当前 mpv 版本或渲染后端不支持。';
    } else if (lower.contains('没有产生放大')) {
      reason =
          '滤镜已经挂载，但画面没有实际放大。通常是 NVIDIA 驱动没有开启'
          '“RTX 视频增强 → 超分辨率”，或者当前窗口不比视频大。'
          '请在全屏状态下重新选择这一档。';
    } else if (lower.contains('failed to enable nvidia') ||
        lower.contains('super resolution') ||
        lower.contains('inactive')) {
      reason =
          'NVIDIA 驱动拒绝启用超分辨率。请打开 NVIDIA 控制面板 → 视频 → '
          '调整视频图像设置，勾选“RTX 视频增强 → 超分辨率”，'
          '再重新选择这一档。';
    } else if (lower.contains('d3d11') ||
        lower.contains('hwupload') ||
        lower.contains('autoconvert')) {
      reason =
          '当前播放链路拿不到 D3D11 硬件帧。请确认设置里已开启硬件解码，'
          '并更新显卡驱动。';
    } else {
      reason = '原因：$text';
    }
    return 'RTX VSR 没有生效：$reason 已回退到真人均衡档。';
  }

  /// 切换超分风格（自动 / 动漫 / 真人），立即按当前档位重新应用。
  Future<void> setShaderStyle(ShaderStyle style) async {
    if (_shaderBusy || style == _shaderStyle) {
      return;
    }
    _shaderStyle = style;
    _notify();
    if (_shaderQuality == ShaderQuality.off ||
        _shaderQuality == ShaderQuality.rtxVsr) {
      return;
    }
    _shaderBusy = true;
    _notify();
    try {
      final result = await engine.setShaderQuality(
        _shaderQuality,
        style: effectiveShaderStyle,
      );
      _shaderApplied = result.enabled;
      _rtxActive = false;
      _error = null;
    } catch (error) {
      _shaderQuality = ShaderQuality.off;
      _shaderApplied = false;
      _fail('切换超分风格失败：$error');
    } finally {
      _shaderBusy = false;
      _notify();
    }
  }

  /// 全屏时切换到更锐利的缩放核；失败不影响播放。
  Future<void> setFullscreenScaling(bool enabled) async {
    try {
      await engine.setFullscreenScaling(enabled);
    } catch (error) {
      _fail('切换全屏缩放失败：$error');
    }
  }

  Future<void> setAudioTrack(int? id) async {
    try {
      await engine.setAudioTrack(id);
      // mpv 的 track-list selected 状态不是同步更新的，稍等一轮再读。
      await Future<void>.delayed(const Duration(milliseconds: 200));
      await refreshDiagnostics();
    } catch (error) {
      _fail('切换音轨失败：$error');
    }
  }

  Future<void> setSubtitleTrack(int? id) async {
    try {
      await engine.setSubtitleTrack(id);
      await Future<void>.delayed(const Duration(milliseconds: 200));
      await refreshDiagnostics();
    } catch (error) {
      _fail('切换字幕失败：$error');
    }
  }

  Future<void> refreshDiagnostics() async {
    try {
      _diagnostics = await engine.readDiagnostics();
      _diagnosticsError = null;
      _notify();
    } catch (error) {
      // 诊断信息读不到不影响播放，但要让设置面板知道可以重试。
      _diagnosticsError = '视频信息读取失败：$error';
      _notify();
    }
  }

  Future<Uint8List?> takeScreenshot() => engine.takeScreenshotPng();

  Future<void> switchEpisode(int index) async {
    if (index < 0 ||
        index >= session.episodes.length ||
        index == _episodeIndex) {
      return;
    }
    _episodeIndex = index;
    // 新一集可能没有相同序号的源，回落到第一条。
    _sourceIndex = _sourceIndex.clamp(0, episode.sources.length - 1);
    await _reopen();
  }

  Future<void> switchSource(int index) async {
    if (index < 0 || index >= episode.sources.length || index == _sourceIndex) {
      return;
    }
    _sourceIndex = index;
    _position = Duration.zero;
    _duration = Duration.zero;
    _buffer = Duration.zero;
    _error = null;
    _notify();
    try {
      final opened = await _openCurrent(useResolver: false);
      if (!opened) {
        return;
      }
      await refreshDiagnostics();
      _refreshDiagnosticsLater();
    } catch (error) {
      _fail('切换片源失败：$error', loadFailure: true);
    }
  }

  Future<void> nextEpisode() => switchEpisode(_episodeIndex + 1);

  Future<void> previousEpisode() => switchEpisode(_episodeIndex - 1);

  Future<void> _reopen() async {
    _position = Duration.zero;
    _duration = Duration.zero;
    _buffer = Duration.zero;
    _error = null;
    _notify();
    try {
      final opened = await _openCurrent();
      if (!opened) {
        return;
      }
      await refreshDiagnostics();
      _refreshDiagnosticsLater();
    } catch (error) {
      _fail('切换片源失败：$error', loadFailure: true);
    }
  }

  void _onPlaying(bool value) {
    _playing = value;
    _notify();
  }

  void _onPosition(Duration value) {
    _position = value;
    _notify();
  }

  void _onDuration(Duration value) {
    _duration = value;
    _notify();
  }

  void _onBuffer(Duration value) {
    _buffer = value;
    _notify();
  }

  void _onBuffering(bool value) {
    _buffering = value;
    _notify();
  }

  /// mpv 只会在真正解出画面后给出视频宽度，用它结束加载态最可靠。
  void _onVideoWidth(int? value) {
    if (value != null && value > 0) {
      _markLoaded();
    }
  }

  void _onEngineError(String message) {
    final text = message.trim();
    if (text.isEmpty) {
      return;
    }
    _loadTicker?.cancel();
    _loading = false;
    if (!_firstFrameSeen) {
      _loadFailed = true;
    }
    _fail('播放出错：$text');
  }

  void _fail(String message, {bool loadFailure = false}) {
    // 播放失败既要在界面上可见，也要能事后从日志里查到原因。
    AppLogger.instance.warn('播放失败：$message');
    _error = message;
    if (loadFailure) {
      _loadFailed = true;
      _loading = false;
      _loadTicker?.cancel();
    }
    _notify();
  }

  void _notify() {
    if (!_disposed) {
      notifyListeners();
    }
  }

  @override
  void dispose() {
    _disposed = true;
    _diagnosticsTimer?.cancel();
    _loadTicker?.cancel();
    for (final subscription in _subscriptions) {
      unawaited(subscription.cancel());
    }
    unawaited(engine.dispose());
    super.dispose();
  }
}
