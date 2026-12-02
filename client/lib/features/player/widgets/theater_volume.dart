import 'package:material_ui/material_ui.dart';

import '../controller/playback_controller.dart';
import '../theater_style.dart';
import 'theater_controls.dart';
import 'volume_hover_control.dart';

/// 剧场底栏的音量按钮：点击静音，悬停时在上方展开竖向滑杆。
///
/// 悬停与滑杆交互由 [VolumeHoverControl] 统一实现，这里只把剧场配色和
/// 播放器状态接进去。
class TheaterVolumeControl extends StatelessWidget {
  const TheaterVolumeControl({super.key, required this.playback});

  final PlaybackController playback;

  @override
  Widget build(BuildContext context) {
    final muted = playback.muted || playback.volume <= 0.5;
    return VolumeHoverControl(
      value: muted ? 0 : playback.volume.clamp(0.0, 100.0).toDouble(),
      onChanged: playback.setVolume,
      accentColor: TheaterColors.accent,
      trackColor: TheaterColors.line,
      thumbColor: TheaterColors.ink,
      labelStyle: TheaterText.clock.copyWith(fontSize: 10.5),
      trigger: TheaterIconAction(
        icon: muted ? Icons.volume_off_rounded : Icons.volume_up_rounded,
        tooltip: muted ? '取消静音' : '静音',
        onPressed: playback.toggleMute,
        size: 19,
      ),
    );
  }
}
