import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../../../core/player/player_engine.dart';
import '../../../../design/tokens.dart';
import '../../controller/playback_controller.dart';
import '../../controller/player_danmaku_controller.dart';
import 'theater_panel_common.dart';
import 'theater_video_info_section.dart';

/// 播放设置：画面、声音、字幕与视频文件信息。
class TheaterSettingsPanel extends StatefulWidget {
  const TheaterSettingsPanel({
    super.key,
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
  State<TheaterSettingsPanel> createState() => _TheaterSettingsPanelState();
}

class _TheaterSettingsPanelState extends State<TheaterSettingsPanel> {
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
        TheaterPanelHeader(title: '播放设置', onClose: widget.onClose),
        Expanded(
          child: SingleChildScrollView(
            padding: const EdgeInsets.fromLTRB(22, 18, 22, 28),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                const TheaterSectionTitle(title: '画面', first: true),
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
                      TheaterChoiceChip(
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
                      TheaterChoiceChip(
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
                    TheaterChoiceChip(
                      key: const ValueKey<String>('hardware-on'),
                      label: '自动',
                      selected: playback.hardwareDecoding,
                      onTap: () => playback.setHardwareDecoding(true),
                    ),
                    TheaterChoiceChip(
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
                const TheaterSectionTitle(title: '声音'),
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
                        TheaterChoiceChip(
                          label: _trackLabel(track),
                          selected: track.selected,
                          onTap: () => playback.setAudioTrack(track.id),
                        ),
                    ],
                  ),
                ],
                if (subtitleTracks.isNotEmpty) ...<Widget>[
                  const SizedBox(height: 26),
                  const TheaterSectionTitle(title: '字幕'),
                  Wrap(
                    spacing: 6,
                    runSpacing: 6,
                    children: <Widget>[
                      TheaterChoiceChip(
                        label: '关闭',
                        selected: !subtitleTracks.any(
                          (track) => track.selected,
                        ),
                        onTap: () => playback.setSubtitleTrack(null),
                      ),
                      for (final track in subtitleTracks)
                        TheaterChoiceChip(
                          label: _trackLabel(track),
                          selected: track.selected,
                          onTap: () => playback.setSubtitleTrack(track.id),
                        ),
                    ],
                  ),
                ],
                const SizedBox(height: 26),
                const TheaterSectionTitle(title: '弹幕'),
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
                    TheaterChoiceChip(
                      key: const ValueKey<String>('danmaku-on'),
                      label: '开启',
                      selected: danmaku.enabled,
                      onTap: () => danmaku.setEnabled(true),
                    ),
                    const SizedBox(width: 6),
                    TheaterChoiceChip(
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
                      TheaterChoiceChip(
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
                      TheaterChoiceChip(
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
                      TheaterChoiceChip(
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
                TheaterVideoInfoSection(playback: playback),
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
}
