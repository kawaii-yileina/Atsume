import 'dart:async';

import 'package:material_ui/material_ui.dart';

/// 音量按钮的悬停竖向滑杆。
///
/// 只负责悬停展开、延时收起和竖向拖动映射数值这套交互；按钮外观由调用方
/// 通过 [trigger] 提供，配色由调用方传入。剧场页和图集视频页共用同一份行为，
/// 避免两处规则慢慢分叉。
///
/// 面板挂在外层 Overlay，避免被底栏的 Row 或视频画面的 Stack 裁掉；
/// 鼠标从按钮移到面板时保留 220ms 宽限，不会刚移过去就消失。
class VolumeHoverControl extends StatefulWidget {
  const VolumeHoverControl({
    super.key,
    required this.value,
    required this.trigger,
    required this.onChanged,
    this.onOpenChanged,
    this.accentColor = Colors.white,
    this.trackColor = Colors.white24,
    this.thumbColor = Colors.white,
    this.labelStyle = const TextStyle(color: Colors.white70, fontSize: 10.5),
  });

  /// 当前音量，取值 0 到 100；静音时由调用方传 0。
  final double value;

  /// 音量按钮本体，悬停由本控件统一监听。
  final Widget trigger;

  final ValueChanged<double> onChanged;

  /// 面板展开或收起时通知页面；展开期间页面应暂停控件自动隐藏。
  final ValueChanged<bool>? onOpenChanged;

  final Color accentColor;
  final Color trackColor;
  final Color thumbColor;
  final TextStyle labelStyle;

  @override
  State<VolumeHoverControl> createState() => _VolumeHoverControlState();
}

class _VolumeHoverControlState extends State<VolumeHoverControl> {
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
    widget.onOpenChanged?.call(true);
  }

  void _scheduleHide() {
    _hideTimer?.cancel();
    _hideTimer = Timer(const Duration(milliseconds: 220), () {
      if (!mounted || !_open) {
        return;
      }
      setState(() => _open = false);
      _portal.hide();
      widget.onOpenChanged?.call(false);
    });
  }

  @override
  Widget build(BuildContext context) {
    return OverlayPortal(
      controller: _portal,
      overlayChildBuilder: (context) {
        // Overlay 会给非 Positioned 的子节点套上整屏紧约束，
        // 先用 Align 撑满，再由 Compositor 跟随音量按钮定位。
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
                child: _VolumePanel(
                  value: widget.value,
                  onChanged: widget.onChanged,
                  accentColor: widget.accentColor,
                  trackColor: widget.trackColor,
                  thumbColor: widget.thumbColor,
                  labelStyle: widget.labelStyle,
                ),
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
          child: widget.trigger,
        ),
      ),
    );
  }
}

class _VolumePanel extends StatelessWidget {
  const _VolumePanel({
    required this.value,
    required this.onChanged,
    required this.accentColor,
    required this.trackColor,
    required this.thumbColor,
    required this.labelStyle,
  });

  final double value;
  final ValueChanged<double> onChanged;
  final Color accentColor;
  final Color trackColor;
  final Color thumbColor;
  final TextStyle labelStyle;

  @override
  Widget build(BuildContext context) {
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
          Text('${value.round()}%', style: labelStyle),
          const SizedBox(height: 8),
          _VerticalVolumeSlider(
            value: value,
            onChanged: onChanged,
            accentColor: accentColor,
            trackColor: trackColor,
            thumbColor: thumbColor,
          ),
        ],
      ),
    );
  }
}

/// 竖向音量滑杆。
///
/// 轨道在 [SizedBox] 里上下各留 4px 空白，指针位置按轨道实际范围换算，
/// 保证拖到轨道最上端是 100%、最下端是 0%，不会因为留白提前到顶。
class _VerticalVolumeSlider extends StatelessWidget {
  const _VerticalVolumeSlider({
    required this.value,
    required this.onChanged,
    required this.accentColor,
    required this.trackColor,
    required this.thumbColor,
  });

  static const double _trackHeight = 104;
  static const double _trackWidth = 4;

  /// 轨道到容器上下边的留白。
  static const double _trackInset = 4;

  final double value;
  final ValueChanged<double> onChanged;
  final Color accentColor;
  final Color trackColor;
  final Color thumbColor;

  void _update(Offset localPosition) {
    final ratio =
        ((_trackInset + _trackHeight - localPosition.dy) / _trackHeight).clamp(
          0.0,
          1.0,
        );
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
          height: _trackHeight + _trackInset * 2,
          child: Stack(
            alignment: Alignment.center,
            children: <Widget>[
              Container(
                width: _trackWidth,
                height: _trackHeight,
                decoration: BoxDecoration(
                  color: trackColor,
                  borderRadius: BorderRadius.circular(999),
                ),
              ),
              Positioned(
                bottom: _trackInset,
                child: Container(
                  width: _trackWidth,
                  height: _trackHeight * ratio,
                  decoration: BoxDecoration(
                    color: accentColor,
                    borderRadius: BorderRadius.circular(999),
                  ),
                ),
              ),
              Positioned(
                bottom: _trackInset + _trackHeight * ratio - 6,
                child: Container(
                  width: 12,
                  height: 12,
                  decoration: BoxDecoration(
                    color: thumbColor,
                    shape: BoxShape.circle,
                    boxShadow: const <BoxShadow>[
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
