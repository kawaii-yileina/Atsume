import 'package:material_ui/material_ui.dart';

import '../../../core/player/player_engine.dart';
import '../controller/playback_controller.dart';
import '../controller/player_danmaku_controller.dart';
import '../theater_style.dart';
import 'danmaku_glyph.dart';
import 'theater_controls.dart';
import 'theater_menu.dart';
import 'theater_seek_bar.dart';
import 'theater_volume.dart';

/// 剧场底栏：第一行进度条，第二行播放、当前集和工具组。
///
/// 布局参考 B 站 / Kazumi：进度条独占一行，第二行左边是播放与时间，
/// 中间是当前集信息，右边按使用频率排弹幕、画质、倍速、音量、设置和全屏。
class TheaterBottomBar extends StatelessWidget {
  const TheaterBottomBar({
    super.key,
    required this.playback,
    required this.danmaku,
    required this.isFullscreen,
    required this.onOpenEpisodes,
    required this.onOpenSettings,
    required this.onOpenDanmakuSource,
    required this.onToggleFullscreen,
  });

  static const List<double> _speeds = <double>[0.75, 1, 1.25, 1.5, 2];

  final PlaybackController playback;
  final PlayerDanmakuController danmaku;
  final bool isFullscreen;
  final VoidCallback onOpenEpisodes;
  final VoidCallback onOpenSettings;
  final VoidCallback onOpenDanmakuSource;
  final VoidCallback onToggleFullscreen;

  @override
  Widget build(BuildContext context) {
    final episode = playback.episode;
    final source = playback.source;

    return Container(
      padding: const EdgeInsets.fromLTRB(22, 72, 22, 16),
      decoration: const BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.bottomCenter,
          end: Alignment.topCenter,
          colors: <Color>[Color(0xF708090B), Color(0x0008090B)],
          stops: <double>[0, 1],
        ),
      ),
      child: LayoutBuilder(
        builder: (context, constraints) {
          final compact = constraints.maxWidth < 980;
          return Column(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              TheaterSeekBar(
                position: playback.position,
                duration: playback.duration,
                buffer: playback.buffer,
                onSeek: (value) => playback.seek(value),
              ),
              const SizedBox(height: 2),
              Row(
                children: <Widget>[
                  TheaterIconAction(
                    icon: Icons.skip_previous_rounded,
                    tooltip: '上一集',
                    onPressed: playback.hasPreviousEpisode
                        ? playback.previousEpisode
                        : null,
                  ),
                  TheaterIconAction(
                    icon: playback.playing && !playback.loading
                        ? Icons.pause_rounded
                        : Icons.play_arrow_rounded,
                    tooltip: playback.playing && !playback.loading
                        ? '暂停'
                        : '播放',
                    onPressed: playback.playOrPause,
                    size: 25,
                  ),
                  TheaterIconAction(
                    icon: Icons.skip_next_rounded,
                    tooltip: '下一集',
                    onPressed: playback.hasNextEpisode
                        ? playback.nextEpisode
                        : null,
                  ),
                  const SizedBox(width: 10),
                  Text(
                    '${formatPlaybackTime(playback.position)} / '
                    '${formatPlaybackTime(playback.duration)}',
                    style: TheaterText.clock.copyWith(
                      fontSize: 12,
                      fontFeatures: const <FontFeature>[
                        FontFeature.tabularFigures(),
                      ],
                    ),
                  ),
                  const SizedBox(width: 14),
                  Expanded(
                    child: compact
                        ? const SizedBox.shrink()
                        : Center(
                            child: Tooltip(
                              message: '选集',
                              child: InkWell(
                                onTap: onOpenEpisodes,
                                borderRadius: BorderRadius.circular(6),
                                child: Padding(
                                  padding: const EdgeInsets.symmetric(
                                    horizontal: 8,
                                    vertical: 4,
                                  ),
                                  child: Text(
                                    '${episode.label} · ${source.quality} · '
                                    '${source.label}',
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: TheaterText.clock.copyWith(
                                      color: TheaterColors.muted,
                                    ),
                                  ),
                                ),
                              ),
                            ),
                          ),
                  ),
                  const SizedBox(width: 8),
                  Tooltip(
                    message: _danmakuTooltip(),
                    child: TheaterIconAction(
                      iconBuilder: (enabled) => DanmakuGlyph(
                        on: danmaku.enabled && enabled,
                        dimmed: !enabled,
                      ),
                      tooltip: '',
                      onPressed: danmaku.hasComments ? danmaku.toggle : null,
                    ),
                  ),
                  Tooltip(
                    message: '弹幕源：${danmaku.sourceName}',
                    child: TheaterTextAction(
                      label: danmaku.sourceName,
                      active: danmaku.sourceId == 'bilibili',
                      onPressed: onOpenDanmakuSource,
                    ),
                  ),
                  _ShaderMenu(playback: playback),
                  SpeedMenu(playback: playback),
                  TheaterVolumeControl(playback: playback),
                  TheaterIconAction(
                    icon: Icons.tune_rounded,
                    tooltip: '播放设置',
                    onPressed: onOpenSettings,
                    size: 19,
                  ),
                  TheaterIconAction(
                    icon: isFullscreen
                        ? Icons.fullscreen_exit_rounded
                        : Icons.fullscreen_rounded,
                    tooltip: isFullscreen ? '退出全屏' : '全屏',
                    onPressed: onToggleFullscreen,
                    size: 21,
                  ),
                ],
              ),
            ],
          );
        },
      ),
    );
  }

  String _danmakuTooltip() {
    if (danmaku.loading) {
      return '正在加载弹幕';
    }
    if (danmaku.error != null && danmaku.error!.isNotEmpty) {
      return danmaku.error!;
    }
    if (danmaku.statusMessage.isNotEmpty) {
      return danmaku.statusMessage;
    }
    return danmaku.sourceName;
  }
}

/// 画质与超分档位：关闭 / 轻量 / 均衡 / 高清 / RTX VSR。
///
/// 风格按片种自动选择，需要强制覆盖时去「播放设置」面板改。
class _ShaderMenu extends StatelessWidget {
  const _ShaderMenu({required this.playback});

  final PlaybackController playback;

  @override
  Widget build(BuildContext context) {
    final label = playback.shaderBusy
        ? '切换中'
        : (playback.shaderOn ? playback.shaderQuality.label : '关闭');
    return TheaterMenu<ShaderQuality>(
      title: '画质与超分',
      width: 300,
      entries: ShaderQuality.values.map((quality) {
        final animeBlocked =
            quality == ShaderQuality.rtxVsr && playback.rtxVsrBlockedByAnime;
        final unavailable =
            quality == ShaderQuality.rtxVsr && !playback.rtxVsrAvailable;
        final String label;
        final String detail;
        if (animeBlocked) {
          label = '${quality.label}（动漫不适用）';
          detail = '动漫线条和色块用 Anime4K/高清更明显；RTX VSR 更适合实拍。';
        } else if (unavailable) {
          label = '${quality.label}（不可用）';
          detail = '需要 NVIDIA RTX 显卡并开启驱动超分；当前环境不可用。';
        } else {
          label = quality.label;
          detail = quality.description;
        }
        return TheaterMenuEntry<ShaderQuality>(
          value: quality,
          label: label,
          detail: detail,
          selected: quality == playback.shaderQuality,
          enabled: !playback.shaderBusy && !unavailable,
        );
      }).toList(),
      onSelected: playback.setShaderQuality,
      triggerBuilder: (context, open) => TheaterMenuTrigger(
        tooltip: '画质与超分',
        open: open,
        icon: Icons.hd_outlined,
        label: label,
        active: playback.shaderOn,
      ),
    );
  }
}

/// 播放倍速。
class SpeedMenu extends StatelessWidget {
  const SpeedMenu({super.key, required this.playback});

  final PlaybackController playback;

  @override
  Widget build(BuildContext context) {
    return TheaterMenu<double>(
      title: '播放速度',
      width: 170,
      entries: TheaterBottomBar._speeds
          .map(
            (speed) => TheaterMenuEntry<double>(
              value: speed,
              label: formatPlaybackRate(speed),
              selected: speed == playback.rate,
            ),
          )
          .toList(),
      onSelected: playback.setRate,
      triggerBuilder: (context, open) => TheaterMenuTrigger(
        tooltip: '播放速度',
        open: open,
        label: formatPlaybackRate(playback.rate),
      ),
    );
  }
}

/// 把 1.0 显示成 `1×`，其余保留两位小数。
String formatPlaybackRate(double value) {
  final text = value == value.roundToDouble()
      ? value.toStringAsFixed(0)
      : value
            .toStringAsFixed(2)
            .replaceFirst(RegExp(r'0+$'), '')
            .replaceFirst(RegExp(r'\.$'), '');
  return '$text×';
}
