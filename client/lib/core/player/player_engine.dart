import 'dart:typed_data';

import 'package:material_ui/material_ui.dart';

import 'player_source.dart';

/// 超分档位。
///
/// 动漫走 Anime4K，真人走通用链；同名档位由 [ShaderStyle] 决定具体着色器。
/// RTX VSR 是独立一项，由 NVIDIA 驱动完成，不参与轻量/均衡/高清的分级。
enum ShaderQuality {
  off('关闭', '不加载超分，使用播放器默认缩放。'),
  light('轻量', '低占用档位，适合核显和高分辨率片源。'),
  balanced('均衡', '画质与占用平衡，默认档位。'),
  high('高清', '细节最好，但 GPU 占用最高。'),
  rtxVsr('RTX VSR', 'NVIDIA 驱动级 AI 超分，需要 RTX 显卡、开启驱动超分，且画面尺寸高于视频；更适合实拍。');

  const ShaderQuality(this.label, this.description);

  final String label;
  final String description;
}

/// 超分风格：自动按内容类型选择，也可以在播放设置里强制覆盖。
enum ShaderStyle {
  auto('自动', '动漫用 Anime4K，影视剧用真人链。'),
  anime('动漫', '线条和色块优先，适合动画。'),
  liveAction('真人', '保留皮肤和纹理，适合影视剧和电影。');

  const ShaderStyle(this.label, this.description);

  final String label;
  final String description;
}

/// 一条音轨或字幕轨。
class PlayerTrack {
  const PlayerTrack({
    required this.id,
    required this.type,
    required this.title,
    required this.language,
    required this.codec,
    required this.selected,
  });

  final int id;
  final String type;
  final String title;
  final String language;
  final String codec;
  final bool selected;

  /// 面板里显示的名称：标题优先，其次语言，最后回退到编号。
  String get displayName {
    final name = title.trim();
    if (name.isNotEmpty) {
      return name;
    }
    final lang = language.trim();
    if (lang.isNotEmpty) {
      return lang;
    }
    return '$type #$id';
  }
}

/// 播放引擎诊断信息，只保留排查和 UI 需要展示的字段。
class PlayerDiagnostics {
  const PlayerDiagnostics({
    required this.mpvVersion,
    required this.hardwareDecoder,
    required this.width,
    required this.height,
    required this.pixelFormat,
    required this.videoFps,
    required this.containerFps,
    required this.droppedFrames,
    required this.shaderCount,
    this.containerFormat = '',
    this.fileSizeBytes,
    this.videoCodec = '',
    this.videoBitrate,
    this.audioCodec = '',
    this.audioBitrate,
    this.audioChannels = '',
    this.audioSampleRate = '',
    this.colorPrimaries = '',
    this.colorGamma = '',
    this.hdrPeak = '',
    this.outputWidth,
    this.outputHeight,
    this.windowWidth,
    this.windowHeight,
    this.hwPixelFormat = '',
    this.displayFps = '',
    this.audioTracks = const <PlayerTrack>[],
    this.subtitleTracks = const <PlayerTrack>[],
    this.shaderFiles = const <String>[],
    this.shaderError = '',
    this.shaderRtx = false,
    this.gpuApi = '',
    this.gpuContext = '',
  });

  final String mpvVersion;
  final String hardwareDecoder;
  final int? width;
  final int? height;
  final String pixelFormat;
  final String videoFps;
  final String containerFps;
  final int? droppedFrames;
  final int shaderCount;

  final String containerFormat;
  final int? fileSizeBytes;
  final String videoCodec;
  final int? videoBitrate;
  final String audioCodec;
  final int? audioBitrate;
  final String audioChannels;
  final String audioSampleRate;
  final String colorPrimaries;
  final String colorGamma;
  final String hdrPeak;
  final int? outputWidth;
  final int? outputHeight;
  final int? windowWidth;
  final int? windowHeight;
  final String hwPixelFormat;
  final String displayFps;
  final List<PlayerTrack> audioTracks;
  final List<PlayerTrack> subtitleTracks;
  final List<String> shaderFiles;

  /// 着色器编译或加载错误；为空表示最近一次切换没有报错。
  final String shaderError;

  /// 最近一次超分是否由 RTX VSR 完成。
  final bool shaderRtx;

  /// 当前 mpv 渲染 API 与上下文；RTX VSR 需要 d3d11 才能生效。
  final String gpuApi;
  final String gpuContext;

  String? get resolution =>
      (width == null || height == null) ? null : '$width×$height';

  String? get outputResolution => (outputWidth == null || outputHeight == null)
      ? null
      : '$outputWidth×$outputHeight';

  /// 是否是 HDR 片源：sig-peak 大于 1、primaries 为 bt.2020，或 gamma 为 PQ/HLG。
  bool get isHdr {
    final peak = double.tryParse(hdrPeak.trim());
    if (peak != null && peak > 1.0) {
      return true;
    }
    final primaries = colorPrimaries.toLowerCase();
    final gamma = colorGamma.toLowerCase();
    return primaries.contains('2020') ||
        gamma.contains('pq') ||
        gamma.contains('hlg');
  }
}

/// 超分档位的执行结果。
class ShaderApplyResult {
  const ShaderApplyResult({
    required this.quality,
    required this.shaderCount,
    this.error = '',
    this.style = ShaderStyle.anime,
    this.rtx = false,
  });

  final ShaderQuality quality;
  final int shaderCount;
  final String error;

  /// 实际使用的风格（自动档会解析成动漫或真人）
  final ShaderStyle style;

  /// 是否走 NVIDIA RTX VSR
  final bool rtx;

  bool get enabled => quality != ShaderQuality.off;
}

/// 播放器抽象层。
///
/// 这是页面唯一允许依赖的播放接口。换 libmpv 版本、换渲染管线、甚至以后
/// 不用 media_kit，都只改实现类，页面与 controller 不动。
abstract interface class PlayerEngine {
  /// 画面组件。页面只负责放在布局里，不关心纹理怎么来的。
  Widget buildVideoSurface();

  bool get isPlaying;

  Stream<bool> get playingStream;
  Stream<Duration> get positionStream;
  Stream<Duration> get durationStream;
  Stream<Duration> get bufferStream;
  Stream<bool> get bufferingStream;
  Stream<String> get errorStream;

  /// 超分运行期失败。
  ///
  /// 主要用于 RTX VSR：滤镜已经挂上，但驱动没有开启超分、硬件解码不可用
  /// 或滤镜在后续帧被禁用时，mpv 只会写日志，不会让 [setShaderQuality] 报错。
  /// 发出内容为 mpv 原始日志，由页面层翻译成用户能看懂的提示。
  Stream<String> get shaderFailureStream;

  /// 首帧信号：拿到视频画面宽度后发出非空值。
  /// 只靠 duration 或 playing 判断会把“有音轨但没解出画面”的片源当成已加载。
  Stream<int?> get videoWidthStream;

  /// 应用 mpv 基础配置，可重复调用。
  Future<void> initialize();

  Future<void> open(PlayerSource source);
  Future<void> playOrPause();
  Future<void> stop();
  Future<void> seek(Duration position);
  Future<void> setRate(double rate);
  Future<void> setVolume(double volume);

  /// 切换硬解。mpv 在部分渲染器上需要重新打开当前媒体才完全生效。
  Future<void> setHardwareDecoding(bool enabled);

  /// 切换超分档位。
  ///
  /// style 必须是解析后的具体风格（动漫或真人）；自动档由调用方按内容类型决定。
  /// 返回实际生效的着色器数量与风格。
  Future<ShaderApplyResult> setShaderQuality(
    ShaderQuality quality, {
    ShaderStyle style = ShaderStyle.anime,
  });

  /// 全屏时启用更高质量的缩放；退出全屏恢复轻量缩放。
  Future<void> setFullscreenScaling(bool enabled);

  /// 切换音轨或字幕轨；id 为空表示关闭字幕。
  Future<void> setAudioTrack(int? id);
  Future<void> setSubtitleTrack(int? id);

  Future<PlayerDiagnostics> readDiagnostics();

  Future<Uint8List?> takeScreenshotPng();

  Future<void> dispose();
}
