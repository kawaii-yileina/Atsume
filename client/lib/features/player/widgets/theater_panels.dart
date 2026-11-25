import 'dart:async';
import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

import '../../../core/player/player_engine.dart';
import '../../../design/tokens.dart';
import '../controller/playback_controller.dart';
import '../controller/player_danmaku_controller.dart';
import '../controller/theater_chrome_controller.dart';

/// 右侧滑出面板：选集与播放设置。
///
/// 面板属于站点层，使用纸感浅色，不跟剧场深色控件混用。
class TheaterPanels extends StatefulWidget {
  const TheaterPanels({
    super.key,
    required this.playback,
    required this.danmaku,
    required this.chrome,
    required this.onOpenDanmakuSource,
  });

  final PlaybackController playback;
  final PlayerDanmakuController danmaku;
  final TheaterChromeController chrome;
  final VoidCallback onOpenDanmakuSource;

  @override
  State<TheaterPanels> createState() => _TheaterPanelsState();
}

class _TheaterPanelsState extends State<TheaterPanels> {
  // 关闭动画期间 chrome.panel 已经变成 null，保留最后一次内容，
  // 避免设置面板滑出时内容突然变成选集。
  TheaterPanel _lastPanel = TheaterPanel.episodes;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final chrome = widget.chrome;
    final playback = widget.playback;
    final open = chrome.panelOpen;
    if (chrome.panel != null) {
      _lastPanel = chrome.panel!;
    }

    return LayoutBuilder(
      builder: (context, constraints) {
        final width = math.min(400.0, constraints.maxWidth * 0.92);
        return Stack(
          children: <Widget>[
            if (open)
              Positioned.fill(
                child: GestureDetector(
                  behavior: HitTestBehavior.opaque,
                  onTap: chrome.closePanel,
                ),
              ),
            Align(
              alignment: Alignment.centerRight,
              child: IgnorePointer(
                ignoring: !open,
                child: AnimatedSlide(
                  duration: const Duration(milliseconds: 220),
                  curve: Curves.easeOutCubic,
                  offset: open ? Offset.zero : const Offset(1, 0),
                  child: SizedBox(
                    width: width,
                    height: constraints.maxHeight,
                    child: Material(
                      color: colors.panel,
                      borderRadius: NexusRadii.lg,
                      clipBehavior: Clip.antiAlias,
                      child: DecoratedBox(
                        decoration: BoxDecoration(
                          borderRadius: NexusRadii.lg,
                          border: Border(
                            left: BorderSide(color: colors.strong),
                          ),
                        ),
                        child: _lastPanel == TheaterPanel.settings
                            ? _SettingsPanel(
                                playback: playback,
                                danmaku: widget.danmaku,
                                onOpenDanmakuSource: widget.onOpenDanmakuSource,
                                onClose: chrome.closePanel,
                              )
                            : _EpisodesPanel(
                                playback: playback,
                                onClose: chrome.closePanel,
                              ),
                      ),
                    ),
                  ),
                ),
              ),
            ),
          ],
        );
      },
    );
  }
}

class _PanelHeader extends StatelessWidget {
  const _PanelHeader({required this.title, required this.onClose});

  final String title;
  final VoidCallback onClose;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      padding: const EdgeInsets.fromLTRB(22, 16, 12, 14),
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: colors.hairline)),
      ),
      child: Row(
        children: <Widget>[
          Text(title, style: textTheme.titleMedium),
          const Spacer(),
          IconButton(
            onPressed: onClose,
            tooltip: '关闭',
            icon: Icon(Icons.close, size: 18, color: colors.muted),
            padding: EdgeInsets.zero,
            constraints: const BoxConstraints.tightFor(width: 32, height: 32),
            style: IconButton.styleFrom(
              hoverColor: colors.hairline.withValues(alpha: 0.5),
              shape: const RoundedRectangleBorder(borderRadius: NexusRadii.md),
            ),
          ),
        ],
      ),
    );
  }
}

class _EpisodesPanel extends StatelessWidget {
  const _EpisodesPanel({required this.playback, required this.onClose});

  final PlaybackController playback;
  final VoidCallback onClose;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final episodes = playback.session.episodes;
    final watched = episodes.where((episode) => episode.watched).length;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        _PanelHeader(title: '选集', onClose: onClose),
        Expanded(
          child: SingleChildScrollView(
            padding: const EdgeInsets.fromLTRB(22, 18, 22, 28),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  '共 ${episodes.length} 集 · 已看 $watched 集',
                  style: textTheme.labelSmall,
                ),
                const SizedBox(height: 14),
                LayoutBuilder(
                  builder: (context, constraints) {
                    const spacing = 6.0;
                    const columns = 5;
                    final itemWidth =
                        (constraints.maxWidth - spacing * (columns - 1)) /
                        columns;
                    return Wrap(
                      spacing: spacing,
                      runSpacing: spacing,
                      children: episodes.map((episode) {
                        final current = episode.index == playback.episode.index;
                        return SizedBox(
                          width: itemWidth,
                          child: InkWell(
                            onTap: () => playback.switchEpisode(
                              episodes.indexOf(episode),
                            ),
                            child: Container(
                              height: 34,
                              alignment: Alignment.center,
                              decoration: BoxDecoration(
                                borderRadius: NexusRadii.sm,
                                color: current
                                    ? colors.ink
                                    : Colors.transparent,
                                border: Border.all(
                                  color: current ? colors.ink : colors.hairline,
                                ),
                              ),
                              child: Text(
                                episode.index.toString().padLeft(2, '0'),
                                style: textTheme.labelMedium?.copyWith(
                                  fontSize: 11.5,
                                  color: current
                                      ? colors.ground
                                      : episode.watched
                                      ? colors.muted
                                      : colors.ink,
                                ),
                              ),
                            ),
                          ),
                        );
                      }).toList(),
                    );
                  },
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}

/// 播放设置：画面、声音、字幕与视频文件信息。
class _SettingsPanel extends StatefulWidget {
  const _SettingsPanel({
    required this.playback,
    required this.danmaku,
    required this.onOpenDanmakuSource,
    required this.onClose,
  });

  final PlaybackController playback;
  final PlayerDanmakuController danmaku;
  final VoidCallback onOpenDanmakuSource;
  final VoidCallback onClose;

  @override
  State<_SettingsPanel> createState() => _SettingsPanelState();
}

class _SettingsPanelState extends State<_SettingsPanel> {
  Timer? _refreshTimer;

  @override
  void initState() {
    super.initState();
    // 面板打开期间持续刷新帧率、丢帧和输出分辨率，调完设置能立刻看到变化。
    _refreshTimer = Timer.periodic(const Duration(seconds: 2), (_) {
      unawaited(widget.playback.refreshDiagnostics());
    });
  }

  @override
  void dispose() {
    _refreshTimer?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final playback = widget.playback;
    final danmaku = widget.danmaku;
    final diagnostics = playback.diagnostics;
    final audioTracks = diagnostics?.audioTracks ?? const <PlayerTrack>[];
    final subtitleTracks = diagnostics?.subtitleTracks ?? const <PlayerTrack>[];

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        _PanelHeader(title: '播放设置', onClose: widget.onClose),
        Expanded(
          child: SingleChildScrollView(
            padding: const EdgeInsets.fromLTRB(22, 18, 22, 28),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                _SectionTitle(title: '画面', first: true),
                Row(
                  children: <Widget>[
                    Text('超分', style: textTheme.labelSmall),
                    const Spacer(),
                    Text(
                      playback.shaderBusy
                          ? '切换中…'
                          : playback.shaderOn
                          ? '已开启 · ${playback.shaderQuality.label}'
                                '${playback.shaderQuality == ShaderQuality.rtxVsr ? '' : ' · ${playback.shaderStyleSummary}'}'
                          : '已关闭',
                      style: textTheme.bodySmall?.copyWith(
                        color: playback.shaderOn ? colors.accent : colors.muted,
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 10),
                Wrap(
                  spacing: 6,
                  runSpacing: 6,
                  children: <Widget>[
                    for (final quality in ShaderQuality.values)
                      _ChoiceChip(
                        key: ValueKey<String>('shader-${quality.name}'),
                        label:
                            quality == ShaderQuality.rtxVsr &&
                                playback.rtxVsrBlockedByAnime
                            ? '${quality.label}（动漫不适用）'
                            : quality == ShaderQuality.rtxVsr &&
                                  !playback.rtxVsrAvailable
                            ? '${quality.label}（不可用）'
                            : quality.label,
                        selected: playback.shaderQuality == quality,
                        enabled:
                            playback.shaderQuality != quality &&
                            !(quality == ShaderQuality.rtxVsr &&
                                !playback.rtxVsrAvailable),
                        onTap: playback.shaderBusy
                            ? null
                            : () => playback.setShaderQuality(quality),
                      ),
                  ],
                ),
                const SizedBox(height: 8),
                Text(
                  playback.shaderQuality == ShaderQuality.rtxVsr
                      ? 'RTX VSR 由 NVIDIA 驱动放大，不再叠加着色器；需要驱动开启超分，且播放窗口或全屏分辨率高于视频。它更适合实拍，动漫建议用 Anime4K。'
                      : playback.shaderQuality.description,
                  style: textTheme.bodySmall?.copyWith(color: colors.muted),
                ),
                if (playback.rtxVsrBlockedByAnime) ...<Widget>[
                  const SizedBox(height: 4),
                  Text(
                    '当前是动漫内容，RTX VSR 对线条提升不如 Anime4K/高清明显，已置灰。',
                    style: textTheme.bodySmall?.copyWith(color: colors.muted),
                  ),
                ],
                if (playback.shaderQuality == ShaderQuality.rtxVsr &&
                    diagnostics?.outputWidth != null &&
                    diagnostics?.outputHeight != null) ...<Widget>[
                  const SizedBox(height: 4),
                  Text(
                    '当前输出：${diagnostics!.resolution ?? '—'} → '
                    '${diagnostics.outputWidth}×${diagnostics.outputHeight}',
                    style: textTheme.bodySmall?.copyWith(color: colors.muted),
                  ),
                ],
                const SizedBox(height: 14),
                Row(
                  children: <Widget>[
                    Text('超分风格', style: textTheme.labelSmall),
                    const Spacer(),
                    Text(
                      playback.shaderQuality == ShaderQuality.rtxVsr
                          ? '由 RTX VSR 决定'
                          : '当前：${playback.shaderStyleSummary}',
                      style: textTheme.bodySmall?.copyWith(color: colors.muted),
                    ),
                  ],
                ),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 6,
                  runSpacing: 6,
                  children: <Widget>[
                    for (final style in ShaderStyle.values)
                      _ChoiceChip(
                        key: ValueKey<String>('shader-style-${style.name}'),
                        label: style.label,
                        selected: playback.shaderStyle == style,
                        enabled:
                            style != playback.shaderStyle &&
                            playback.shaderQuality != ShaderQuality.rtxVsr,
                        onTap:
                            playback.shaderBusy ||
                                playback.shaderQuality == ShaderQuality.rtxVsr
                            ? null
                            : () => playback.setShaderStyle(style),
                      ),
                  ],
                ),
                const SizedBox(height: 8),
                Text(
                  playback.shaderStyle == ShaderStyle.auto
                      ? '自动：动漫用 Anime4K，影视剧用真人链；影视区里的动漫可以在下面强制改成“动漫”。'
                      : playback.effectiveShaderStyle.description,
                  style: textTheme.bodySmall?.copyWith(color: colors.muted),
                ),
                if (diagnostics?.shaderError.isNotEmpty == true) ...<Widget>[
                  const SizedBox(height: 8),
                  Text(
                    '着色器报错：${diagnostics!.shaderError}',
                    style: textTheme.bodySmall?.copyWith(color: colors.danger),
                  ),
                ],
                const SizedBox(height: 22),
                Text('硬件解码', style: textTheme.labelSmall),
                const SizedBox(height: 10),
                Wrap(
                  spacing: 6,
                  runSpacing: 6,
                  children: <Widget>[
                    _ChoiceChip(
                      key: const ValueKey<String>('hardware-on'),
                      label: '自动',
                      selected: playback.hardwareDecoding,
                      onTap: () => playback.setHardwareDecoding(true),
                    ),
                    _ChoiceChip(
                      key: const ValueKey<String>('hardware-off'),
                      label: '关闭',
                      selected: !playback.hardwareDecoding,
                      onTap: () => playback.setHardwareDecoding(false),
                    ),
                  ],
                ),
                const SizedBox(height: 8),
                Text(
                  '切换硬解后重新打开当前集会完全生效；全屏时自动使用更锐利的缩放。',
                  style: textTheme.bodySmall?.copyWith(color: colors.muted),
                ),
                const SizedBox(height: 26),
                _SectionTitle(title: '声音'),
                Row(
                  children: <Widget>[
                    Text('音量', style: textTheme.labelSmall),
                    const Spacer(),
                    Text(
                      '${playback.volume.round()}%',
                      style: textTheme.labelMedium,
                    ),
                  ],
                ),
                SliderTheme(
                  data: SliderThemeData(
                    trackHeight: 2,
                    activeTrackColor: colors.accent,
                    inactiveTrackColor: colors.strong,
                    thumbColor: colors.accent,
                    overlayColor: colors.accent.withValues(alpha: 0.12),
                    thumbShape: const RoundSliderThumbShape(
                      enabledThumbRadius: 4,
                    ),
                    overlayShape: const RoundSliderOverlayShape(
                      overlayRadius: 12,
                    ),
                  ),
                  child: Slider(
                    value: playback.volume.clamp(0, 100),
                    max: 100,
                    onChanged: playback.setVolume,
                  ),
                ),
                if (audioTracks.length > 1) ...<Widget>[
                  const SizedBox(height: 14),
                  Text('音轨', style: textTheme.labelSmall),
                  const SizedBox(height: 10),
                  Wrap(
                    spacing: 6,
                    runSpacing: 6,
                    children: <Widget>[
                      for (final track in audioTracks)
                        _ChoiceChip(
                          label: _trackLabel(track),
                          selected: track.selected,
                          onTap: () => playback.setAudioTrack(track.id),
                        ),
                    ],
                  ),
                ],
                if (subtitleTracks.isNotEmpty) ...<Widget>[
                  const SizedBox(height: 26),
                  _SectionTitle(title: '字幕'),
                  Wrap(
                    spacing: 6,
                    runSpacing: 6,
                    children: <Widget>[
                      _ChoiceChip(
                        label: '关闭',
                        selected: !subtitleTracks.any(
                          (track) => track.selected,
                        ),
                        onTap: () => playback.setSubtitleTrack(null),
                      ),
                      for (final track in subtitleTracks)
                        _ChoiceChip(
                          label: _trackLabel(track),
                          selected: track.selected,
                          onTap: () => playback.setSubtitleTrack(track.id),
                        ),
                    ],
                  ),
                ],
                const SizedBox(height: 26),
                _SectionTitle(title: '弹幕'),
                Row(
                  children: <Widget>[
                    Text('显示弹幕', style: textTheme.labelSmall),
                    const Spacer(),
                    Text(
                      danmaku.loading
                          ? '加载中…'
                          : danmaku.statusMessage.isEmpty
                          ? danmaku.sourceName
                          : danmaku.statusMessage,
                      style: textTheme.bodySmall?.copyWith(
                        color: danmaku.error == null
                            ? colors.muted
                            : colors.danger,
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 10),
                Row(
                  children: <Widget>[
                    _ChoiceChip(
                      key: const ValueKey<String>('danmaku-on'),
                      label: '开启',
                      selected: danmaku.enabled,
                      onTap: () => danmaku.setEnabled(true),
                    ),
                    const SizedBox(width: 6),
                    _ChoiceChip(
                      key: const ValueKey<String>('danmaku-off'),
                      label: '关闭',
                      selected: !danmaku.enabled,
                      onTap: () => danmaku.setEnabled(false),
                    ),
                    const Spacer(),
                    TextButton(
                      onPressed: widget.onOpenDanmakuSource,
                      style: TextButton.styleFrom(
                        foregroundColor: colors.accent,
                        padding: const EdgeInsets.symmetric(
                          horizontal: 6,
                          vertical: 2,
                        ),
                        minimumSize: Size.zero,
                        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                        textStyle: textTheme.bodySmall,
                      ),
                      child: Text('来源：${danmaku.sourceName}'),
                    ),
                  ],
                ),
                if (danmaku.error != null &&
                    danmaku.error!.isNotEmpty) ...<Widget>[
                  const SizedBox(height: 8),
                  Text(
                    danmaku.error!,
                    style: textTheme.bodySmall?.copyWith(color: colors.danger),
                  ),
                ],
                const SizedBox(height: 16),
                Text('字号', style: textTheme.labelSmall),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 6,
                  runSpacing: 6,
                  children: <Widget>[
                    for (final size in <double>[16, 18, 20, 22])
                      _ChoiceChip(
                        label: '${size.round()}',
                        selected: danmaku.fontSize == size,
                        onTap: () => danmaku.setFontSize(size),
                      ),
                  ],
                ),
                const SizedBox(height: 16),
                Text('透明度', style: textTheme.labelSmall),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 6,
                  runSpacing: 6,
                  children: <Widget>[
                    for (final value in <double>[0.4, 0.6, 0.8, 1.0])
                      _ChoiceChip(
                        label: value == 1.0
                            ? '不透明'
                            : '${(value * 100).round()}%',
                        selected: (danmaku.opacity - value).abs() < 0.01,
                        onTap: () => danmaku.setOpacity(value),
                      ),
                  ],
                ),
                const SizedBox(height: 16),
                Text('显示区域', style: textTheme.labelSmall),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 6,
                  runSpacing: 6,
                  children: <Widget>[
                    for (final value in <double>[0.5, 0.75, 1.0])
                      _ChoiceChip(
                        label: value == 1.0
                            ? '全屏'
                            : '${(value * 100).round()}%',
                        selected: (danmaku.displayArea - value).abs() < 0.01,
                        onTap: () => danmaku.setDisplayArea(value),
                      ),
                  ],
                ),
                const SizedBox(height: 8),
                Text(
                  '弹幕绘制在画面上层，命中区域不会挡住播放与控件操作。',
                  style: textTheme.bodySmall?.copyWith(color: colors.muted),
                ),
                const SizedBox(height: 26),
                Row(
                  children: <Widget>[
                    Text('视频信息', style: textTheme.labelSmall),
                    const Spacer(),
                    TextButton(
                      onPressed: playback.refreshDiagnostics,
                      style: TextButton.styleFrom(
                        foregroundColor: colors.accent,
                        padding: const EdgeInsets.symmetric(
                          horizontal: 6,
                          vertical: 2,
                        ),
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
                  _Fact(
                    label: '源画面',
                    value:
                        '${diagnostics.resolution ?? '—'}'
                        '${_pixelFormat(diagnostics).isEmpty ? '' : ' · ${_pixelFormat(diagnostics)}'}',
                  ),
                  _Fact(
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
                        style: textTheme.bodySmall?.copyWith(
                          color: colors.muted,
                        ),
                      ),
                    ),
                  _Fact(
                    label: '容器',
                    value: _joinParts(<String>[
                      _shortContainer(diagnostics.containerFormat),
                      _formatFileSize(diagnostics.fileSizeBytes),
                    ]),
                  ),
                  _Fact(
                    label: '视频',
                    value: _joinParts(<String>[
                      _shortCodec(diagnostics.videoCodec),
                      _formatBitrate(diagnostics.videoBitrate),
                      diagnostics.containerFps.isEmpty
                          ? ''
                          : '${_formatFps(diagnostics.containerFps)} fps',
                    ]),
                  ),
                  _Fact(
                    label: '色彩',
                    value: _joinParts(<String>[
                      diagnostics.isHdr ? 'HDR' : 'SDR',
                      diagnostics.colorPrimaries,
                      diagnostics.colorGamma,
                    ]),
                  ),
                  _Fact(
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
                  _Fact(
                    label: '轨道',
                    value:
                        '${audioTracks.length} 音轨 · ${subtitleTracks.length} 字幕',
                  ),
                  _Fact(
                    label: '解码',
                    value: diagnostics.hardwareDecoder.isEmpty
                        ? '软件解码'
                        : diagnostics.hardwareDecoder,
                  ),
                  _Fact(
                    label: '超分',
                    value: playback.shaderOn
                        ? '${playback.shaderQuality.label} · '
                              '${diagnostics.shaderFiles.length} 个着色器'
                        : '关闭',
                  ),
                  _Fact(
                    label: '丢帧',
                    value: diagnostics.droppedFrames?.toString() ?? '—',
                  ),
                  _Fact(
                    label: 'mpv',
                    value: diagnostics.mpvVersion.isEmpty
                        ? '—'
                        : diagnostics.mpvVersion,
                  ),
                ],
              ],
            ),
          ),
        ),
      ],
    );
  }

  String _trackLabel(PlayerTrack track) {
    final codec = track.codec.trim();
    return codec.isEmpty ? track.displayName : '${track.displayName} · $codec';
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

class _SectionTitle extends StatelessWidget {
  const _SectionTitle({required this.title, this.first = false});

  final String title;
  final bool first;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    return Padding(
      padding: EdgeInsets.only(top: first ? 0 : 6, bottom: 12),
      child: Row(
        children: <Widget>[
          Text(title, style: textTheme.labelSmall),
          const SizedBox(width: 10),
          Expanded(child: Container(height: 1, color: colors.hairline)),
        ],
      ),
    );
  }
}

class _ChoiceChip extends StatelessWidget {
  const _ChoiceChip({
    super.key,
    required this.label,
    required this.selected,
    required this.onTap,
    this.enabled = true,
  });

  final String label;
  final bool selected;
  final VoidCallback? onTap;
  final bool enabled;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    return InkWell(
      onTap: enabled ? onTap : null,
      borderRadius: NexusRadii.sm,
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 120),
        curve: Curves.easeOut,
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 7),
        decoration: BoxDecoration(
          color: selected ? colors.ink : Colors.transparent,
          borderRadius: NexusRadii.sm,
          border: Border.all(
            color: selected
                ? colors.ink
                : enabled
                ? colors.hairline
                : colors.hairline.withValues(alpha: 0.5),
          ),
        ),
        child: Text(
          label,
          style: textTheme.bodySmall?.copyWith(
            fontSize: 12,
            color: selected
                ? colors.ground
                : enabled
                ? colors.ink
                : colors.muted,
          ),
        ),
      ),
    );
  }
}

class _Fact extends StatelessWidget {
  const _Fact({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 4),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          SizedBox(width: 68, child: Text(label, style: textTheme.labelSmall)),
          Expanded(
            child: Text(
              value,
              style: textTheme.labelMedium?.copyWith(
                fontSize: 11.5,
                height: 1.5,
                color: colors.ink,
              ),
            ),
          ),
        ],
      ),
    );
  }
}
