import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../controller/playback_controller.dart';
import '../theater_style.dart';
import 'theater_controls.dart';

/// 音量按钮：点击静音，悬停时在上方展开竖向滑杆。
///
/// 竖向滑杆用独立 Overlay 定位，避免被底栏的 Row 裁掉；
/// 鼠标从按钮移到滑杆时保留 220ms 的宽限，不会刚移过去就消失。
class TheaterVolumeControl extends StatefulWidget {
  const TheaterVolumeControl({super.key, required this.playback});

  final PlaybackController playback;

  @override
  State<TheaterVolumeControl> createState() => _TheaterVolumeControlState();
}

class _TheaterVolumeControlState extends State<TheaterVolumeControl> {
  final LayerLink _link = LayerLink();
  final OverlayPortalController _portal = OverlayPortalController();
  Timer? _hideTimer;
  bool _open = false;

  @override
  void dispose() {
    _hideTimer?.cancel();
    super.dispose();
  }

  void _show() {
    _hideTimer?.cancel();
    if (_open) {
      return;
    }
    setState(() => _open = true);
    _portal.show();
  }

  void _scheduleHide() {
    _hideTimer?.cancel();
    _hideTimer = Timer(const Duration(milliseconds: 220), () {
      if (!mounted || !_open) {
        return;
      }
      setState(() => _open = false);
      _portal.hide();
    });
  }

  @override
  Widget build(BuildContext context) {
    final playback = widget.playback;
    final muted = playback.muted || playback.volume <= 0.5;
    return OverlayPortal(
      controller: _portal,
      overlayChildBuilder: (context) {
        // Overlay 会给非 Positioned 的 overlay 子节点套上整屏的紧约束，
        // 直接放面板会被拉伸成整屏黑块。这里先用 Align 撑满 overlay 并给
        // 面板松约束，再由 CompositedTransformFollower 跟着音量键移动。
        return Align(
          alignment: Alignment.topLeft,
          child: CompositedTransformFollower(
            link: _link,
            showWhenUnlinked: false,
            targetAnchor: Alignment.topCenter,
            followerAnchor: Alignment.bottomCenter,
            offset: const Offset(0, -8),
            child: MouseRegion(
              onEnter: (_) => _hideTimer?.cancel(),
              onExit: (_) => _scheduleHide(),
              child: TweenAnimationBuilder<double>(
                tween: Tween<double>(begin: 0.94, end: 1),
                duration: const Duration(milliseconds: 140),
                curve: Curves.easeOutCubic,
                builder: (context, value, child) => Transform.scale(
                  alignment: Alignment.bottomCenter,
                  scale: value,
                  child: Opacity(
                    opacity: ((value - 0.94) / 0.06).clamp(0.0, 1.0),
                    child: child,
                  ),
                ),
                child: _VolumePanel(playback: playback),
              ),
            ),
          ),
        );
      },
      child: CompositedTransformTarget(
        link: _link,
        child: MouseRegion(
          onEnter: (_) => _show(),
          onExit: (_) => _scheduleHide(),
          child: TheaterIconAction(
            icon: muted ? Icons.volume_off_rounded : Icons.volume_up_rounded,
            tooltip: muted ? '取消静音' : '静音',
            onPressed: playback.toggleMute,
            size: 19,
          ),
        ),
      ),
    );
  }
}

class _VolumePanel extends StatelessWidget {
  const _VolumePanel({required this.playback});

  final PlaybackController playback;

  @override
  Widget build(BuildContext context) {
    final muted = playback.muted || playback.volume <= 0.5;
    final value = muted ? 0.0 : playback.volume.clamp(0.0, 100.0).toDouble();
    return Container(
      key: const Key('volume-panel'),
      width: 52,
      padding: const EdgeInsets.fromLTRB(8, 10, 8, 12),
      decoration: BoxDecoration(
        color: const Color(0xFA121519),
        borderRadius: BorderRadius.circular(10),
        border: Border.all(color: const Color(0x26EDEAE3)),
        boxShadow: const <BoxShadow>[
          BoxShadow(
            color: Color(0x66000000),
            blurRadius: 16,
            offset: Offset(0, 6),
          ),
        ],
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          Text(
            '${value.round()}%',
            style: TheaterText.clock.copyWith(fontSize: 10.5),
          ),
          const SizedBox(height: 8),
          _VerticalVolumeSlider(value: value, onChanged: playback.setVolume),
        ],
      ),
    );
  }
}

class _VerticalVolumeSlider extends StatelessWidget {
  const _VerticalVolumeSlider({required this.value, required this.onChanged});

  static const double _trackHeight = 104;
  static const double _trackWidth = 4;

  final double value;
  final ValueChanged<double> onChanged;

  void _update(Offset localPosition) {
    final ratio = (1 - localPosition.dy / _trackHeight).clamp(0.0, 1.0);
    onChanged(ratio * 100);
  }

  @override
  Widget build(BuildContext context) {
    final ratio = (value / 100).clamp(0.0, 1.0).toDouble();
    return Semantics(
      label: '音量',
      value: '${value.round()}%',
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTapDown: (details) => _update(details.localPosition),
        onVerticalDragStart: (details) => _update(details.localPosition),
        onVerticalDragUpdate: (details) => _update(details.localPosition),
        child: SizedBox(
          key: const Key('volume-slider'),
          width: 28,
          height: _trackHeight + 8,
          child: Stack(
            alignment: Alignment.center,
            children: <Widget>[
              Container(
                width: _trackWidth,
                height: _trackHeight,
                decoration: BoxDecoration(
                  color: TheaterColors.line,
                  borderRadius: BorderRadius.circular(999),
                ),
              ),
              Positioned(
                bottom: 4,
                child: Container(
                  width: _trackWidth,
                  height: _trackHeight * ratio,
                  decoration: BoxDecoration(
                    color: TheaterColors.accent,
                    borderRadius: BorderRadius.circular(999),
                  ),
                ),
              ),
              Positioned(
                bottom: 4 + _trackHeight * ratio - 6,
                child: Container(
                  width: 12,
                  height: 12,
                  decoration: const BoxDecoration(
                    color: TheaterColors.ink,
                    shape: BoxShape.circle,
                    boxShadow: <BoxShadow>[
                      BoxShadow(color: Color(0x66000000), blurRadius: 4),
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
