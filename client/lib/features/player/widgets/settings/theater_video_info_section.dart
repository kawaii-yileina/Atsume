import 'package:material_ui/material_ui.dart';

import '../../../../core/player/player_engine.dart';
import '../../../../design/tokens.dart';
import '../../controller/playback_controller.dart';
import 'theater_panel_common.dart';

/// 设置面板最下方的视频信息：源/输出画面、容器、编解码、轨道与超分状态。
class TheaterVideoInfoSection extends StatelessWidget {
  const TheaterVideoInfoSection({super.key, required this.playback});

  final PlaybackController playback;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final diagnostics = playback.diagnostics;
    final audioTracks = diagnostics?.audioTracks ?? const <PlayerTrack>[];
    final subtitleTracks = diagnostics?.subtitleTracks ?? const <PlayerTrack>[];

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Text('视频信息', style: textTheme.labelSmall),
            const Spacer(),
            TextButton(
              onPressed: playback.refreshDiagnostics,
              style: TextButton.styleFrom(
                foregroundColor: colors.accent,
                padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
                minimumSize: Size.zero,
                tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                textStyle: textTheme.bodySmall,
              ),
              child: const Text('刷新'),
            ),
          ],
        ),
        const SizedBox(height: 8),
        if (diagnostics == null)
          Text(
            playback.diagnosticsError ?? '正在读取视频信息…',
            style: textTheme.bodySmall?.copyWith(
              color: playback.diagnosticsError == null
                  ? colors.muted
                  : colors.danger,
            ),
          )
        else ...<Widget>[
          TheaterFactRow(
            label: '源画面',
            value:
                '${diagnostics.resolution ?? '—'}'
                '${_pixelFormat(diagnostics).isEmpty ? '' : ' · ${_pixelFormat(diagnostics)}'}',
          ),
          TheaterFactRow(
            label: '输出画面',
            value: _joinParts(<String>[
              diagnostics.outputResolution ?? '',
              diagnostics.displayFps.isEmpty
                  ? ''
                  : '${_formatFps(diagnostics.displayFps)} Hz',
            ]),
          ),
          if (_isUpscaled(diagnostics))
            Padding(
              padding: const EdgeInsets.only(top: 2, bottom: 6),
              child: Text(
                '源画面小于输出画面，会被放大；锐度取决于超分档位和源片本身。',
                style: textTheme.bodySmall?.copyWith(color: colors.muted),
              ),
            ),
          TheaterFactRow(
            label: '容器',
            value: _joinParts(<String>[
              _shortContainer(diagnostics.containerFormat),
              _formatFileSize(diagnostics.fileSizeBytes),
            ]),
          ),
          TheaterFactRow(
            label: '视频',
            value: _joinParts(<String>[
              _shortCodec(diagnostics.videoCodec),
              _formatBitrate(diagnostics.videoBitrate),
              diagnostics.containerFps.isEmpty
                  ? ''
                  : '${_formatFps(diagnostics.containerFps)} fps',
            ]),
          ),
          TheaterFactRow(
            label: '色彩',
            value: _joinParts(<String>[
              diagnostics.isHdr ? 'HDR' : 'SDR',
              diagnostics.colorPrimaries,
              diagnostics.colorGamma,
            ]),
          ),
          TheaterFactRow(
            label: '音频',
            value: _joinParts(<String>[
              diagnostics.audioCodec,
              _formatBitrate(diagnostics.audioBitrate),
              _formatChannels(diagnostics.audioChannels),
              diagnostics.audioSampleRate.isEmpty
                  ? ''
                  : '${diagnostics.audioSampleRate} Hz',
            ]),
          ),
          TheaterFactRow(
            label: '轨道',
            value: '${audioTracks.length} 音轨 · ${subtitleTracks.length} 字幕',
          ),
          TheaterFactRow(
            label: '解码',
            value: diagnostics.hardwareDecoder.isEmpty
                ? '软件解码'
                : diagnostics.hardwareDecoder,
          ),
          TheaterFactRow(
            label: '超分',
            value: playback.shaderOn
                ? '${playback.shaderQuality.label} · '
                      '${diagnostics.shaderFiles.length} 个着色器'
                : '关闭',
          ),
          TheaterFactRow(
            label: '丢帧',
            value: diagnostics.droppedFrames?.toString() ?? '—',
          ),
          TheaterFactRow(
            label: 'mpv',
            value: diagnostics.mpvVersion.isEmpty
                ? '—'
                : diagnostics.mpvVersion,
          ),
        ],
      ],
    );
  }

  /// 硬解时 video-params/pixelformat 会变成 d3d11 之类的 API 名，
  /// 真正的解码像素格式在 hw-pixelformat 里。
  String _pixelFormat(PlayerDiagnostics diagnostics) {
    final api = diagnostics.pixelFormat.trim();
    final hw = diagnostics.hwPixelFormat.trim();
    // 硬解时 hw-pixelformat 才是真实的 nv12/p010；video-params/pixelformat
    // 只会返回 d3d11 这类解码 API 名，对用户没有意义。
    if (hw.isNotEmpty && hw != 'unknown') {
      return hw;
    }
    return api == 'unknown' ? '' : api;
  }

  /// 源画面高度低于输出高度时就是放大显示，说明为什么全屏会显得软。
  bool _isUpscaled(PlayerDiagnostics diagnostics) {
    final source = diagnostics.height;
    final output = diagnostics.outputHeight;
    return source != null && output != null && source < output;
  }

  /// mpv 的 video-codec 会列出全部兼容名，界面上只保留第一个。
  String _shortCodec(String codec) {
    final text = codec.trim();
    if (text.isEmpty) {
      return '';
    }
    return text.split(' / ').first;
  }

  /// file-format 会把同一容器的别名全列出来（mov,mp4,m4a...），只显示第一个。
  String _shortContainer(String container) {
    final text = container.trim();
    if (text.isEmpty) {
      return '';
    }
    return text.split(',').first.trim();
  }

  /// mpv 的帧率常带六位小数，显示成 24 或 23.98 就够了。
  String _formatFps(String value) {
    final fps = double.tryParse(value.trim());
    if (fps == null) {
      return value.trim();
    }
    return fps == fps.roundToDouble()
        ? fps.toStringAsFixed(0)
        : fps.toStringAsFixed(2);
  }

  String _joinParts(List<String> parts) {
    final values = parts
        .map((part) => part.trim())
        .where((part) => part.isNotEmpty && part != 'unknown')
        .toList();
    return values.isEmpty ? '—' : values.join(' · ');
  }

  String _formatBitrate(int? bitsPerSecond) {
    if (bitsPerSecond == null || bitsPerSecond <= 0) {
      return '';
    }
    return '${(bitsPerSecond / 1000000).toStringAsFixed(1)} Mbps';
  }

  String _formatFileSize(int? bytes) {
    if (bytes == null || bytes <= 0) {
      return '';
    }
    final megabytes = bytes / (1024 * 1024);
    if (megabytes >= 1024) {
      return '${(megabytes / 1024).toStringAsFixed(2)} GB';
    }
    return '${megabytes.toStringAsFixed(1)} MB';
  }

  String _formatChannels(String channels) {
    final value = int.tryParse(channels.trim());
    if (value == null || value <= 0) {
      return '';
    }
    return '$value 声道';
  }
}
