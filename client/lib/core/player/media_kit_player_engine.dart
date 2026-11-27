import 'dart:async';
import 'dart:io';
import 'dart:typed_data';

import 'package:material_ui/material_ui.dart';
import 'package:media_kit/media_kit.dart';
import 'package:media_kit_video/media_kit_video.dart';

import '../logging/app_logger.dart';
import 'player_bootstrap.dart';
import 'player_engine.dart';
import 'player_source.dart';
import 'render_target_policy.dart';
import 'rtx_vsr_scale.dart';
import 'shader_library.dart';

/// 基于 media_kit（libmpv + Flutter 纹理）的播放引擎实现。
///
/// 全项目只有这个文件可以直接调用 media_kit 的 Player / NativePlayer。
/// 以后升级 libmpv 或替换渲染管线时，只改这里和 [initializePlayerRuntime]。
class MediaKitPlayerEngine implements PlayerEngine {
  MediaKitPlayerEngine({required this.shaderDirectory}) {
    // 播放内核必须在 Flutter 首帧之后、创建 Player 之前初始化。
    // 放到 main 的 runApp 之前会阻塞平台线程，启动窗口只剩白屏。
    initializePlayerRuntime();
    _player = Player(
      configuration: const PlayerConfiguration(
        title: 'Atsume',
        // 超分编译失败时 mpv 会写 warn/error 日志，只在 error 级别会漏掉一部分。
        logLevel: MPVLogLevel.warn,
      ),
    );
    _videoController = VideoController(_player);
    _logSubscription = _player.stream.log.listen(_onPlayerLog);
    // 媒体加载完成时 libmpv 会把输出尺寸重置成视频分辨率，需要把窗口尺寸再要回来。
    _videoParamsSubscription = _player.stream.videoParams.listen((_) {
      _reapplyOutputSize();
    });
  }

  /// 着色器解压根目录（内部按 anime4k / live_action 分目录）
  final String shaderDirectory;

  late final Player _player;
  late final VideoController _videoController;
  late final StreamSubscription<PlayerLog> _logSubscription;
  late final StreamSubscription<dynamic> _videoParamsSubscription;
  Future<void>? _initialization;
  int _shaderCount = 0;
  String _shaderError = '';
  bool _shaderRtx = false;
  bool _captureRtxLog = false;
  bool _fullscreenScaling = false;
  bool _rtxRescaling = false;
  ShaderStyle _activeRtxStyle = ShaderStyle.liveAction;
  Timer? _vsrRescaleTimer;
  final List<String> _shaderLog = <String>[];
  final StreamController<String> _shaderFailures =
      StreamController<String>.broadcast();
  Timer? _resizeTimer;
  int? _outputWidth;
  int? _outputHeight;
  int? _appliedWidth;
  int? _appliedHeight;

  /// 释放开始后置 true。所有异步回调先检查这个标志，避免在
  /// `_player.dispose()` 之后继续访问 mpv / 视频纹理。
  bool _disposed = false;

  /// `open()` 之后延迟回设输出尺寸的定时器，必须在释放时取消。
  final List<Timer> _openTimers = <Timer>[];

  /// 是否有一次输出尺寸调整正在进行，避免着色器编译和渲染目标重建并发。
  bool _outputApplying = false;

  /// 上一次输出尺寸调整结束的时间，用来判断视频输出是否已经稳定。
  DateTime _lastOutputSettledAt = DateTime.fromMillisecondsSinceEpoch(0);

  /// 当前实际挂到 d3d11vpp 上的放大倍率；窗口尺寸变化时据此决定要不要重挂滤镜。
  double? _appliedRtxScale;

  /// 着色器/滤镜变更的串行队列，避免自动应用和手动切档交错执行。
  Future<void> _shaderGate = Future<void>.value();

  @override
  bool get isPlaying => _player.state.playing;

  @override
  Widget buildVideoSurface() {
    // media_kit 默认把 mpv 输出尺寸设成视频自身分辨率，再由 Flutter 的 Texture
    // 拉伸到窗口；全屏时这层双线性放大正是画面发糊的原因。
    // 这里按控件的物理像素尺寸调用 setSize，让 mpv 在全屏尺寸上做缩放和着色器。
    return LayoutBuilder(
      builder: (context, constraints) {
        final ratio = MediaQuery.devicePixelRatioOf(context);
        var width = constraints.maxWidth * ratio;
        var height = constraints.maxHeight * ratio;
        // 按视频宽高比缩到控件内，避免输出纹理里再出现一层黑边。
        final videoAspect = _videoAspect();
        if (videoAspect != null && width > 0 && height > 0) {
          final boxAspect = width / height;
          if (boxAspect > videoAspect) {
            width = height * videoAspect;
          } else {
            height = width / videoAspect;
          }
        }
        _scheduleOutputResize(width.round(), height.round());
        return Video(
          controller: _videoController,
          controls: NoVideoControls,
          fit: BoxFit.contain,
        );
      },
    );
  }

  double? _videoAspect() {
    final width = _player.state.width;
    final height = _player.state.height;
    if (width != null && height != null && width > 0 && height > 0) {
      return width / height;
    }
    final rect = _videoController.rect.value;
    if (rect != null && rect.width > 0 && rect.height > 0) {
      return rect.width / rect.height;
    }
    return null;
  }

  /// 窗口或全屏尺寸变化时重建 mpv 输出纹理；拖拽窗口时做一点防抖。
  ///
  /// 每次重建都会销毁并重新注册 GPU 纹理，必然有一帧卡顿，所以防抖时间
  /// 放到 260ms：用户拖拽窗口的过程中不再反复重建，松手后只重建一次。
  void _scheduleOutputResize(int width, int height) {
    if (_disposed) {
      return;
    }
    if (width <= 1 || height <= 1) {
      return;
    }
    if (width == _appliedWidth && height == _appliedHeight) {
      return;
    }
    _outputWidth = width;
    _outputHeight = height;
    if (!outputResizeWorthRebuilding(
      appliedWidth: _appliedWidth,
      appliedHeight: _appliedHeight,
      width: width,
      height: height,
    )) {
      return;
    }
    _resizeTimer?.cancel();
    _resizeTimer = Timer(const Duration(milliseconds: 260), () {
      if (_disposed) {
        return;
      }
      unawaited(_applyOutputSize(width, height));
    });
  }

  /// 视频参数变化后重新申请窗口尺寸；libmpv 会把输出重置成源分辨率。
  void _reapplyOutputSize() {
    if (_disposed) {
      return;
    }
    final width = _outputWidth;
    final height = _outputHeight;
    if (width == null || height == null) {
      return;
    }
    _resizeTimer?.cancel();
    _resizeTimer = Timer(const Duration(milliseconds: 260), () {
      if (_disposed) {
        return;
      }
      unawaited(_applyOutputSize(width, height, force: true));
    });
  }

  /// 等 VideoController 的平台实现就绪后再改输出尺寸；失败会按最新尺寸重试。
  Future<void> _applyOutputSize(
    int width,
    int height, {
    bool force = false,
  }) async {
    if (_disposed) {
      return;
    }
    // 上一次重建还没结束就再来一次，会把两次纹理重建叠在一起，画面会连续卡顿。
    // 这里先排队，等当前这次结束后再按最新尺寸处理。
    if (_outputApplying) {
      _resizeTimer?.cancel();
      _resizeTimer = Timer(const Duration(milliseconds: 140), () {
        if (_disposed) {
          return;
        }
        unawaited(_applyOutputSize(width, height, force: force));
      });
      return;
    }
    _outputApplying = true;
    try {
      await _videoController.platform.future;
      // 等待平台实现期间播放器可能已经释放，后续 setSize 会访问已销毁的纹理。
      if (_disposed) {
        return;
      }
      // 等待期间窗口可能又变了，用最新目标尺寸覆盖旧请求。
      if (_outputWidth != width || _outputHeight != height) {
        return;
      }
      final sizeChanged = width != _appliedWidth || height != _appliedHeight;
      if (!force && !sizeChanged) {
        return;
      }
      await _videoController.setSize(width: width, height: height);
      if (_disposed) {
        return;
      }
      _appliedWidth = width;
      _appliedHeight = height;
      // 只在实际尺寸变化时重算 VSR 倍率；open 后的强制回设尺寸不重算，
      // 否则会连续重挂滤镜，画面闪一下。
      if (sizeChanged && _shaderRtx && !_rtxRescaling) {
        _scheduleRtxRescale();
      }
    } catch (_) {
      // 刚启动或全屏切换时纹理可能还没准备好，稍后重试一次。
      if (_disposed) {
        return;
      }
      _resizeTimer?.cancel();
      _resizeTimer = Timer(const Duration(milliseconds: 600), () {
        if (_disposed) {
          return;
        }
        final targetWidth = _outputWidth;
        final targetHeight = _outputHeight;
        if (targetWidth != null &&
            targetHeight != null &&
            (targetWidth != _appliedWidth || targetHeight != _appliedHeight)) {
          unawaited(_applyOutputSize(targetWidth, targetHeight));
        }
      });
    } finally {
      _outputApplying = false;
      _lastOutputSettledAt = DateTime.now();
    }
  }

  /// 把着色器/滤镜操作排进串行队列。
  ///
  /// 队列本身总是正常结束：单个操作失败只把错误交回调用方，
  /// 不会让后续操作卡在已失败的 Future 上。
  Future<T> _serializeShaderWork<T>(Future<T> Function() work) {
    if (_disposed) {
      return Future<T>.error(StateError('播放器已释放，操作已取消'));
    }
    final result = Completer<T>();
    _shaderGate = _shaderGate.then((_) async {
      // 排队期间可能已经进入释放流程：此时 work() 会访问已释放的 mpv。
      if (_disposed) {
        result.completeError(StateError('播放器已释放，操作已取消'));
        return;
      }
      try {
        result.complete(await work());
      } catch (error, stackTrace) {
        result.completeError(error, stackTrace);
      }
    });
    return result.future;
  }

  /// 等视频输出完成首帧配置、并且没有正在进行的尺寸重建。
  ///
  /// 片源刚打开时 mpv 会重建一次视频输出；这时候写 `glsl-shaders`，着色器
  /// 编译会被打断，日志里是 “No compiled shaders”，画面还会变成一块纯色。
  /// 滤镜（d3d11vpp）同理，在重建期间挂载会被驱动判为 inactive。
  Future<void> _waitForStableVideoOutput(NativePlayer native) async {
    const maxAttempts = 20;
    for (var attempt = 0; attempt < maxAttempts; attempt++) {
      // 释放开始后不必再等输出稳定，直接交还给释放流程。
      if (_disposed) {
        return;
      }
      final configured = (await _readNativeProperty(
        native,
        'vo-configured',
      )).trim();
      final outWidth =
          int.tryParse(
            (await _readNativeProperty(native, 'video-out-params/w')).trim(),
          ) ??
          0;
      final resizing = _resizeTimer?.isActive ?? false;
      final idleFor = DateTime.now().difference(_lastOutputSettledAt);
      if (configured == 'yes' &&
          outWidth > 0 &&
          !_outputApplying &&
          !resizing &&
          idleFor >= const Duration(milliseconds: 120)) {
        return;
      }
      await Future<void>.delayed(const Duration(milliseconds: 100));
    }
  }

  @override
  Stream<bool> get playingStream => _player.stream.playing;

  @override
  Stream<Duration> get positionStream => _player.stream.position;

  @override
  Stream<Duration> get durationStream => _player.stream.duration;

  @override
  Stream<Duration> get bufferStream => _player.stream.buffer;

  @override
  Stream<bool> get bufferingStream => _player.stream.buffering;

  @override
  Stream<String> get errorStream => _player.stream.error;

  @override
  Stream<String> get shaderFailureStream => _shaderFailures.stream;

  @override
  Stream<int?> get videoWidthStream => _player.stream.width;

  @override
  Future<void> initialize() {
    if (_disposed) {
      return Future<void>.value();
    }
    return _initialization ??= _configureMpv();
  }

  Future<void> _configureMpv() async {
    final native = _player.platform;
    if (native is! NativePlayer) {
      return;
    }
    if (_disposed) {
      return;
    }
    // RTX VSR 的 d3d11vpp 需要 D3D11 硬件帧；auto-safe 在部分机器上会
    // 选到拷贝模式或软件解码，导致滤镜挂上却不放大。Windows 固定用
    // d3d11va，解码器不支持时 mpv 会自动回退到软件解码。
    await native.setProperty('hwdec', _preferredHardwareDecoder);
    await native.setProperty('profile', 'gpu-hq');
    await native.setProperty('cache', 'yes');
    await native.setProperty('demuxer-max-bytes', '128MiB');
    // 窗口模式保持平衡的缩放质量，全屏时再切到 ewa_lanczossharp。
    await _applyScaling(fullscreen: false);
  }

  /// 当前正在进行的 open 调用。释放时要等它结束，避免 `_player.open`
  /// 与 `_player.dispose()` 并发。
  Future<void>? _openFuture;

  @override
  Future<void> open(PlayerSource source) {
    final operation = _open(source);
    _openFuture = operation;
    return operation;
  }

  Future<void> _open(PlayerSource source) async {
    if (_disposed) {
      return;
    }
    await initialize();
    if (_disposed) {
      return;
    }
    await _player.open(
      Media(
        source.url,
        httpHeaders: source.headers.isEmpty ? null : source.headers,
      ),
      play: true,
    );
    if (_disposed) {
      return;
    }
    // 换源时上一组延迟回设任务已经没有意义，先取消再登记新的。
    for (final timer in _openTimers) {
      timer.cancel();
    }
    _openTimers.clear();
    final targetWidth = _outputWidth;
    final targetHeight = _outputHeight;
    if (targetWidth != null &&
        targetHeight != null &&
        (targetWidth != _appliedWidth || targetHeight != _appliedHeight)) {
      unawaited(_applyOutputSize(targetWidth, targetHeight));
    }
    // libmpv 在文件加载完成前后会重新设置输出尺寸，稳定后再强制要回窗口尺寸。
    // 定时器必须持有引用：播放器可能在 2 秒内就被释放，回调不能继续访问纹理。
    for (final delay in <int>[900, 2200]) {
      late final Timer timer;
      timer = Timer(Duration(milliseconds: delay), () {
        _openTimers.remove(timer);
        if (_disposed) {
          return;
        }
        final width = _outputWidth;
        final height = _outputHeight;
        if (width != null && height != null) {
          unawaited(_applyOutputSize(width, height, force: true));
        }
      });
      _openTimers.add(timer);
    }
  }

  @override
  Future<void> playOrPause() => _player.playOrPause();

  @override
  Future<void> stop() => _player.stop();

  @override
  Future<void> seek(Duration position) => _player.seek(position);

  @override
  Future<void> setRate(double rate) => _player.setRate(rate);

  @override
  Future<void> setVolume(double volume) => _player.setVolume(volume);

  @override
  Future<void> setHardwareDecoding(bool enabled) async {
    await initialize();
    final native = _player.platform;
    if (native is NativePlayer) {
      await native.setProperty(
        'hwdec',
        enabled ? _preferredHardwareDecoder : 'no',
      );
    }
  }

  /// Windows 用 d3d11va 才能让 d3d11vpp 拿到 D3D11 硬件帧；
  /// 其他平台沿用 mpv 的安全自动选择。
  String get _preferredHardwareDecoder =>
      Platform.isWindows ? 'd3d11va' : 'auto-safe';

  @override
  Future<ShaderApplyResult> setShaderQuality(
    ShaderQuality quality, {
    ShaderStyle style = ShaderStyle.anime,
  }) {
    // 打开片源后的自动应用和用户手动切档可能同时发生；两次写 glsl-shaders
    // 交错会让 mpv 在半初始化状态编译，直接报 “No compiled shaders”。
    // 所有着色器/滤镜变更统一排队执行。
    return _serializeShaderWork(() => _applyShaderQuality(quality, style));
  }

  Future<ShaderApplyResult> _applyShaderQuality(
    ShaderQuality quality,
    ShaderStyle style,
  ) async {
    await initialize();
    final native = _player.platform;
    if (native is! NativePlayer) {
      throw StateError('当前播放器不是 libmpv 后端，无法加载着色器');
    }

    if (quality == ShaderQuality.off) {
      await _clearShaderPipeline(native);
      _shaderCount = 0;
      _shaderRtx = false;
      _shaderError = '';
      _shaderLog.clear();
      return const ShaderApplyResult(
        quality: ShaderQuality.off,
        shaderCount: 0,
      );
    }

    if (quality == ShaderQuality.rtxVsr) {
      return _applyRtxVsr(native, style);
    }

    // 真人轻量档不加载 CNN：用 mpv 自带的 ewa_lanczossharp，
    // 对实拍皮肤和纹理比 Anime4K 更自然，也几乎不增加显存占用。
    if (style == ShaderStyle.liveAction && quality == ShaderQuality.light) {
      await _clearShaderPipeline(native);
      await _applyScaling(fullscreen: _fullscreenScaling);
      _shaderCount = 0;
      _shaderRtx = false;
      _shaderError = '';
      _shaderLog.clear();
      return const ShaderApplyResult(
        quality: ShaderQuality.light,
        shaderCount: 0,
        style: ShaderStyle.liveAction,
      );
    }

    final paths = await ShaderLibrary(targetDirectory: shaderDirectory)
        .ensure(quality, style);
    if (paths.isEmpty) {
      throw StateError('超分档位没有对应的着色器文件');
    }

    // 切回 GLSL 链前先摘掉 RTX VSR，避免重复放大。
    await _removeRtxVsr(native);
    // 等视频输出稳定后再编译；否则着色器会被 vo 重建打断。
    await _waitForStableVideoOutput(native);

    String? failure;
    for (var attempt = 1; attempt <= 2; attempt++) {
      _shaderLog.clear();
      // Windows 上 mpv 的列表分隔符是分号。
      await native.setProperty('glsl-shaders', paths.join(';'));

      // 光设置成功不够，读回确认真生效，避免界面显示“已开启”但实际没加载。
      final applied = await native.getProperty('glsl-shaders');
      if (applied.trim().isEmpty) {
        failure = 'mpv 没有接受着色器列表';
      } else {
        // 给 mpv 一帧时间编译；编译失败会进日志，不能只看属性是否写入成功。
        await Future<void>.delayed(const Duration(milliseconds: 400));
        if (_shaderLog.isEmpty) {
          _shaderCount = paths.length;
          _shaderRtx = false;
          _appliedRtxScale = null;
          _shaderError = '';
          return ShaderApplyResult(
            quality: quality,
            shaderCount: _shaderCount,
            style: style,
          );
        }
        failure = _shaderLog.join('；');
      }

      // 编译失败大多是视频输出重建那一瞬间被打断，清空后等稳定再试一次。
      // 真正的着色器错误会连续两次失败，仍然会如实报给用户。
      await native.setProperty('glsl-shaders', '');
      if (attempt == 1) {
        await Future<void>.delayed(const Duration(milliseconds: 250));
        await _waitForStableVideoOutput(native);
      }
    }

    _shaderCount = 0;
    _shaderError = failure ?? '未知原因';
    throw StateError('着色器没有编译通过：$_shaderError');
  }

  /// 挂载 NVIDIA RTX VSR。
  ///
  /// mpv 通过 d3d11vpp 调用驱动超分；它需要 D3D11 硬件帧，并且是否真正
  /// 放大还取决于驱动里的“RTX 视频增强”开关。只读属性成功不代表生效，
  /// 所以这里同时做两件事：
  /// 1. 观察 mpv 日志，捕获驱动拒绝启用扩展的警告；
  /// 2. 观察 `video-out-params` 是否真的变成放大后的尺寸。
  /// 任何一项失败都抛错，由 controller 回退到真人链并给出原因。
  Future<ShaderApplyResult> _applyRtxVsr(
    NativePlayer native,
    ShaderStyle style,
  ) async {
    _vsrRescaleTimer?.cancel();
    _shaderLog.clear();
    _shaderError = '';

    var sourceWidth = int.tryParse(
      await _readNativeProperty(native, 'video-params/w'),
    );
    var sourceHeight = int.tryParse(
      await _readNativeProperty(native, 'video-params/h'),
    );
    // 播放器刚打开时视频参数还没就绪，等第一帧再决定放大倍率。
    for (var attempt = 0; attempt < 8; attempt++) {
      if (sourceWidth != null && sourceHeight != null) {
        break;
      }
      await Future<void>.delayed(const Duration(milliseconds: 200));
      sourceWidth = int.tryParse(
        await _readNativeProperty(native, 'video-params/w'),
      );
      sourceHeight = int.tryParse(
        await _readNativeProperty(native, 'video-params/h'),
      );
    }

    final scale = computeRtxVsrScale(
      sourceWidth: sourceWidth,
      sourceHeight: sourceHeight,
      targetWidth: _outputWidth,
      targetHeight: _outputHeight,
    );
    // RTX VSR 失败时界面只显示一句结论，排查需要原始尺寸和倍率，这里落一份日志。
    AppLogger.instance.info(
      'RTX VSR 尝试：源 ${sourceWidth ?? '未知'}x${sourceHeight ?? '未知'}，'
      '目标 ${_outputWidth ?? '未知'}x${_outputHeight ?? '未知'}，倍率 ${scale ?? '无'}',
    );

    // 窗口缩小时不重挂滤镜：当前倍率已经把画面放大到超过显示尺寸，
    // 再重算只会多一次滤镜重建、画面卡一下。只有窗口明显变大、
    // 现有倍率不够用时才重新挂载。
    if (_shaderRtx &&
        !shouldReapplyRtxScale(
          appliedScale: _appliedRtxScale,
          targetScale: scale,
        )) {
      return ShaderApplyResult(
        quality: ShaderQuality.rtxVsr,
        shaderCount: 0,
        style: style,
        rtx: true,
      );
    }

    if (scale == null) {
      // 没有放大空间时也要把旧的 GLSL 链摘干净，否则界面显示“已关闭”，
      // 实际还在跑上一档的着色器。
      await native.setProperty('glsl-shaders', '');
      await _removeRtxVsr(native);
      _shaderError =
          '当前画面渲染尺寸 ${_outputWidth}x$_outputHeight 不比视频 '
          '${sourceWidth}x$sourceHeight 大，RTX VSR 没有放大空间。'
          '请全屏或放大播放窗口后再选这一档。';
      AppLogger.instance.warn('RTX VSR 未启用：$_shaderError');
      throw StateError(_shaderError);
    }

    // 输出尺寸刚变化时 vo 还在重建，此时挂滤镜会被驱动判为 inactive。
    await _waitForStableVideoOutput(native);

    // 先清掉 GLSL 链，否则会出现“驱动先放大一次、着色器再放大一次”。
    await native.setProperty('glsl-shaders', '');
    await _removeRtxVsr(native);

    final hwdec = await _readNativeProperty(native, 'hwdec-current');
    final gpuApi = await _readNativeProperty(native, 'gpu-api');

    final filter =
        '@atsume-vsr:d3d11vpp=format=nv12:scale=$scale:scaling-mode=nvidia';
    AppLogger.instance.info(
      'RTX VSR 挂载滤镜：$filter（解码：${hwdec.isEmpty ? '未知' : hwdec}，'
      '渲染：${gpuApi.isEmpty ? '未知' : gpuApi}）',
    );
    _captureRtxLog = true;
    try {
      await native.setProperty('vf', filter);
    } on Exception catch (error) {
      _captureRtxLog = false;
      _shaderError = 'mpv 不接受 RTX VSR 滤镜：$error';
      AppLogger.instance.warn('RTX VSR 未启用：$_shaderError');
      throw StateError(_shaderError);
    }

    final applied = await _readNativeProperty(native, 'vf');
    if (!applied.contains('d3d11vpp')) {
      _captureRtxLog = false;
      _shaderError = 'mpv 没有挂上 RTX VSR 滤镜（当前解码：$hwdec，渲染：$gpuApi）。';
      AppLogger.instance.warn('RTX VSR 未启用：$_shaderError vf=$applied');
      throw StateError(_shaderError);
    }

    // 滤镜在第一帧初始化；给 1.5 秒观察失败日志和实际输出尺寸。
    var scaled = false;
    for (var attempt = 0; attempt < 6; attempt++) {
      await Future<void>.delayed(const Duration(milliseconds: 250));
      if (_shaderLog.isNotEmpty) {
        break;
      }
      final outWidth = int.tryParse(
        await _readNativeProperty(native, 'video-out-params/w'),
      );
      if (sourceWidth != null &&
          outWidth != null &&
          outWidth > (sourceWidth * 1.05).round()) {
        scaled = true;
        break;
      }
    }
    _captureRtxLog = false;

    if (_shaderLog.isNotEmpty) {
      _shaderError = _shaderLog.join('；');
      AppLogger.instance.warn('RTX VSR 未启用：mpv 报告 $_shaderError');
      await _removeRtxVsr(native);
      throw StateError(_shaderError);
    }

    if (!scaled && _player.state.playing && sourceWidth != null) {
      _shaderError =
          'RTX VSR 滤镜已挂载，但没有产生放大后的画面'
          '（解码：${hwdec.isEmpty ? '未知' : hwdec}，渲染：'
          '${gpuApi.isEmpty ? '未知' : gpuApi}）。';
      AppLogger.instance.warn('RTX VSR 未启用：$_shaderError 倍率=$scale');
      await _removeRtxVsr(native);
      throw StateError(_shaderError);
    }

    _shaderCount = 0;
    _shaderRtx = true;
    _appliedRtxScale = scale;
    _activeRtxStyle = style;
    _shaderError = '';
    AppLogger.instance.info('RTX VSR 已生效：倍率 $scale，输出已放大');
    return ShaderApplyResult(
      quality: ShaderQuality.rtxVsr,
      shaderCount: 0,
      style: style,
      rtx: true,
    );
  }

  /// 窗口或全屏尺寸变化后按新目标重新计算 VSR 放大倍率。
  ///
  /// 只在窗口明显变大、现有倍率不够用时重挂；窗口缩小时由
  /// [_applyRtxVsr] 直接沿用原倍率，避免每次拖拽都重建滤镜。
  void _scheduleRtxRescale() {
    if (_disposed) {
      return;
    }
    _vsrRescaleTimer?.cancel();
    _vsrRescaleTimer = Timer(const Duration(milliseconds: 700), () {
      if (_disposed) {
        return;
      }
      unawaited(_rescaleRtx());
    });
  }

  Future<void> _rescaleRtx() async {
    if (_disposed || !_shaderRtx || _rtxRescaling) {
      return;
    }
    final native = _player.platform;
    if (native is! NativePlayer) {
      return;
    }
    _rtxRescaling = true;
    try {
      await _serializeShaderWork(() async {
        try {
          await _applyRtxVsr(native, _activeRtxStyle);
        } catch (error) {
          // 刚重建渲染目标时滤镜可能还没就绪，等一拍再试一次，
          // 避免一次瞬时失败就把用户降级到 ArtCNN。
          await Future<void>.delayed(const Duration(milliseconds: 400));
          await _applyRtxVsr(native, _activeRtxStyle);
        }
      });
    } catch (error) {
      _shaderError = '$error';
      _emitShaderFailure(_shaderError);
    } finally {
      _rtxRescaling = false;
    }
  }

  Future<String> _readNativeProperty(NativePlayer native, String name) {
    return native
        .getProperty(name)
        .timeout(const Duration(milliseconds: 800), onTimeout: () => '')
        .catchError((Object _) => '');
  }

  Future<void> _removeRtxVsr(NativePlayer native) async {
    _vsrRescaleTimer?.cancel();
    _shaderRtx = false;
    _appliedRtxScale = null;
    try {
      final current = await native.getProperty('vf');
      if (current.contains('atsume-vsr')) {
        await native.setProperty('vf', '');
      }
    } on Exception {
      // 滤镜属性不可读时不影响后续切换；下一次设置 vf 会覆盖它。
    }
  }

  Future<void> _clearShaderPipeline(NativePlayer native) async {
    await native.setProperty('glsl-shaders', '');
    await _removeRtxVsr(native);
  }

  @override
  Future<void> setFullscreenScaling(bool enabled) async {
    _fullscreenScaling = enabled;
    await initialize();
    final native = _player.platform;
    if (native is NativePlayer) {
      await _applyScaling(fullscreen: enabled);
    }
  }

  /// 全屏时用更锐利的缩放核；窗口模式保留较轻的 Lanczos，减少 GPU 占用。
  Future<void> _applyScaling({required bool fullscreen}) async {
    final native = _player.platform;
    if (native is! NativePlayer) {
      return;
    }
    if (fullscreen) {
      await native.setProperty('scale', 'ewa_lanczossharp');
      await native.setProperty('cscale', 'ewa_lanczossharp');
      await native.setProperty('dscale', 'mitchell');
      await native.setProperty('correct-downscaling', 'yes');
      await native.setProperty('linear-downscaling', 'no');
    } else {
      await native.setProperty('scale', 'lanczos');
      await native.setProperty('cscale', 'bilinear');
      await native.setProperty('dscale', 'mitchell');
      await native.setProperty('correct-downscaling', 'yes');
      await native.setProperty('linear-downscaling', 'yes');
    }
  }

  @override
  Future<void> setAudioTrack(int? id) async {
    final native = _player.platform;
    if (native is NativePlayer) {
      await native.setProperty('aid', id == null ? 'no' : '$id');
    }
  }

  @override
  Future<void> setSubtitleTrack(int? id) async {
    final native = _player.platform;
    if (native is NativePlayer) {
      await native.setProperty('sid', id == null ? 'no' : '$id');
    }
  }

  @override
  Future<PlayerDiagnostics> readDiagnostics() async {
    final native = _player.platform;
    if (native is! NativePlayer) {
      return const PlayerDiagnostics(
        mpvVersion: '',
        hardwareDecoder: '',
        width: null,
        height: null,
        pixelFormat: '',
        videoFps: '',
        containerFps: '',
        droppedFrames: null,
        shaderCount: 0,
      );
    }

    Future<String> read(String name) => native
        .getProperty(name)
        .timeout(const Duration(milliseconds: 800), onTimeout: () => '')
        .catchError((Object _) => '');

    final values = await Future.wait(<Future<String>>[
      read('mpv-version'),
      read('hwdec-current'),
      read('video-params/w'),
      read('video-params/h'),
      read('video-params/pixelformat'),
      read('estimated-vf-fps'),
      read('container-fps'),
      read('frame-drop-count'),
      read('file-format'),
      read('file-size'),
      read('video-codec'),
      read('video-bitrate'),
      read('audio-codec-name'),
      read('audio-bitrate'),
      read('audio-params/channel-count'),
      read('audio-params/samplerate'),
      read('video-params/primaries'),
      read('video-params/gamma'),
      read('video-params/sig-peak'),
      read('osd-width'),
      read('osd-height'),
      read('display-fps'),
      read('glsl-shaders'),
      read('video-out-params/w'),
      read('video-out-params/h'),
      read('window-width'),
      read('window-height'),
      read('video-params/hw-pixelformat'),
      read('gpu-api'),
      read('gpu-context'),
    ]);
    final tracks = await _readTracks(native);
    final shaderFiles = values[22]
        .split(RegExp(r'[;|\r\n]'))
        .map((String path) => path.trim())
        .where((String path) => path.isNotEmpty)
        .toList();

    return PlayerDiagnostics(
      mpvVersion: values[0],
      hardwareDecoder: values[1],
      width: _positiveInt(values[2]),
      height: _positiveInt(values[3]),
      pixelFormat: values[4],
      videoFps: values[5],
      containerFps: values[6],
      droppedFrames: int.tryParse(values[7].trim()),
      shaderCount: _shaderCount,
      containerFormat: values[8],
      fileSizeBytes: _positiveInt(values[9]),
      videoCodec: values[10],
      videoBitrate: _positiveInt(values[11]),
      audioCodec: values[12],
      audioBitrate: _positiveInt(values[13]),
      audioChannels: values[14],
      audioSampleRate: values[15],
      colorPrimaries: values[16],
      colorGamma: values[17],
      hdrPeak: values[18],
      outputWidth: _appliedWidth ?? _outputWidth ?? _positiveInt(values[23]),
      outputHeight: _appliedHeight ?? _outputHeight ?? _positiveInt(values[24]),
      windowWidth: _positiveInt(values[25]),
      windowHeight: _positiveInt(values[26]),
      hwPixelFormat: values[27],
      displayFps: values[21],
      audioTracks: tracks.audio,
      subtitleTracks: tracks.subtitle,
      shaderFiles: shaderFiles,
      shaderError: _shaderError,
      shaderRtx: _shaderRtx,
      gpuApi: values[28],
      gpuContext: values[29],
    );
  }

  /// mpv 在没准备好时会返回 0 或 "unknown"，统一当成未知而不是 0×0。
  int? _positiveInt(String value) {
    final number = int.tryParse(value.trim());
    return number == null || number <= 0 ? null : number;
  }

  Future<({List<PlayerTrack> audio, List<PlayerTrack> subtitle})> _readTracks(
    NativePlayer native,
  ) async {
    Future<String> read(String name) => native
        .getProperty(name)
        .timeout(const Duration(milliseconds: 800), onTimeout: () => '')
        .catchError((Object _) => '');
    final count = int.tryParse((await read('track-list/count')).trim()) ?? 0;
    final audio = <PlayerTrack>[];
    final subtitle = <PlayerTrack>[];
    // 音轨和字幕通常不会太多，限制上限避免异常文件把诊断拖慢。
    for (var index = 0; index < count && index < 16; index++) {
      final prefix = 'track-list/$index';
      final values = await Future.wait(<Future<String>>[
        read('$prefix/type'),
        read('$prefix/id'),
        read('$prefix/title'),
        read('$prefix/lang'),
        read('$prefix/codec'),
        read('$prefix/selected'),
      ]);
      final type = values[0].trim();
      final id = int.tryParse(values[1].trim());
      if (id == null || (type != 'audio' && type != 'sub')) {
        continue;
      }
      final track = PlayerTrack(
        id: id,
        type: type,
        title: values[2],
        language: values[3],
        codec: values[4],
        selected: values[5].trim() == 'yes',
      );
      if (type == 'audio') {
        audio.add(track);
      } else {
        subtitle.add(track);
      }
    }
    return (audio: audio, subtitle: subtitle);
  }

  void _onPlayerLog(PlayerLog log) {
    final text = log.text.trim();
    if (text.isEmpty) {
      return;
    }
    final lower = text.toLowerCase();
    final failed =
        log.level == 'error' ||
        lower.contains('error') ||
        lower.contains('fail') ||
        lower.contains('could not') ||
        lower.contains('disabl') ||
        lower.contains('compile') ||
        lower.contains('unsupported') ||
        lower.contains('not supported') ||
        lower.contains('inactive');

    // RTX 失败的关键日志常常不含 d3d11vpp，例如
    // “Failed to enable NVIDIA RTX Super Resolution”，必须单独识别，
    // 否则滤镜挂上但驱动拒绝时用户看不到任何提示。
    final rtxRelated =
        lower.contains('d3d11vpp') ||
        lower.contains('atsume-vsr') ||
        lower.contains('rtx') ||
        lower.contains('nvidia') ||
        ((lower.contains('hwupload') || lower.contains('autoconvert')) &&
            _captureRtxLog);
    if (rtxRelated && (failed || (_captureRtxLog && log.level == 'error'))) {
      _addShaderLog(text);
      // libmpv/驱动只说一次的关键原因（例如驱动未开启超分）必须落盘，
      // 否则下一次会话只能看到“不可用”，无从判断原因。
      AppLogger.instance.warn('mpv/驱动 RTX 日志：$text');
      if (_shaderRtx && !_captureRtxLog) {
        // 切换时没报错，但后续帧被滤镜链禁用：主动通知页面回退。
        _shaderRtx = false;
        _appliedRtxScale = null;
        _shaderCount = 0;
        _shaderError = text;
        _emitShaderFailure(text);
      }
      return;
    }

    final isShader = lower.contains('shader') || lower.contains('glsl');
    if (!isShader || !failed) {
      return;
    }
    _addShaderLog(text);
  }

  void _addShaderLog(String text) {
    _shaderLog.add(text);
    if (_shaderLog.length > 6) {
      _shaderLog.removeAt(0);
    }
  }

  void _emitShaderFailure(String message) {
    if (!_shaderFailures.isClosed) {
      _shaderFailures.add(message);
    }
  }

  @override
  Future<Uint8List?> takeScreenshotPng() =>
      _player.screenshot(format: 'image/png');

  @override
  Future<void> dispose() async {
    if (_disposed) {
      return;
    }
    _disposed = true;
    _resizeTimer?.cancel();
    _resizeTimer = null;
    _vsrRescaleTimer?.cancel();
    _vsrRescaleTimer = null;
    for (final timer in _openTimers) {
      timer.cancel();
    }
    _openTimers.clear();
    AppLogger.instance.info('开始释放播放器');

    // 先让已经在跑的操作结束，再释放 player。
    // 排队但尚未执行的操作会看到 _disposed 直接放弃，不会访问已释放的 mpv。
    final initialization = _initialization;
    if (initialization != null) {
      try {
        await initialization;
      } catch (error) {
        AppLogger.instance.warn('播放器初始化在释放前失败：$error');
      }
    }
    final openFuture = _openFuture;
    if (openFuture != null) {
      try {
        await openFuture;
      } catch (error) {
        AppLogger.instance.warn('打开片源在释放前失败：$error');
      }
    }
    await _shaderGate;

    await _videoParamsSubscription.cancel();
    await _logSubscription.cancel();
    if (!_shaderFailures.isClosed) {
      await _shaderFailures.close();
    }
    await _player.dispose();
    AppLogger.instance.info('播放器已释放');
  }
}
