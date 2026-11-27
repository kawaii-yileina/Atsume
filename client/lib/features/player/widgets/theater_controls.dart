import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../theater_style.dart';

/// 剧场图标按钮：统一尺寸、悬停底色和禁用态。
class TheaterIconAction extends StatelessWidget {
  const TheaterIconAction({
    super.key,
    this.icon,
    this.iconBuilder,
    required this.tooltip,
    this.onPressed,
    this.active = false,
    this.size = 20,
  }) : assert(icon != null || iconBuilder != null, '图标或图标构造函数二选一');

  final IconData? icon;

  /// 需要保留多色或自绘图形时用它；参数表示按钮当前是否可点。
  final Widget Function(bool enabled)? iconBuilder;

  final String tooltip;
  final VoidCallback? onPressed;
  final bool active;
  final double size;

  @override
  Widget build(BuildContext context) {
    final enabled = onPressed != null;
    final color = !enabled
        ? TheaterColors.muted.withValues(alpha: 0.45)
        : active
        ? TheaterColors.accent
        : TheaterColors.ink;

    return IconButton(
      onPressed: onPressed,
      tooltip: tooltip,
      icon: iconBuilder?.call(enabled) ?? Icon(icon!, size: size, color: color),
      padding: EdgeInsets.zero,
      constraints: const BoxConstraints.tightFor(width: 34, height: 34),
      style: IconButton.styleFrom(
        hoverColor: const Color(0x1FEDEAE3),
        highlightColor: const Color(0x33EDEAE3),
        shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.sm),
      ),
    );
  }
}

/// 剧场主播放键：比普通图标更大、更醒目，作为底栏的视觉焦点。
class TheaterPlayAction extends StatelessWidget {
  const TheaterPlayAction({
    super.key,
    required this.playing,
    required this.onPressed,
  });

  final bool playing;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    return Tooltip(
      message: playing ? '暂停' : '播放',
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 3),
        child: IconButton(
          onPressed: onPressed,
          icon: Icon(
            playing ? Icons.pause : Icons.play_arrow,
            size: 24,
            color: TheaterColors.background,
          ),
          padding: EdgeInsets.zero,
          constraints: const BoxConstraints.tightFor(width: 40, height: 40),
          style: IconButton.styleFrom(
            backgroundColor: TheaterColors.accent,
            hoverColor: TheaterColors.accentHover,
            shape: const CircleBorder(),
          ),
        ),
      ),
    );
  }
}

/// 弹出菜单的触发按钮。
///
/// 点击由外层 [TheaterMenu] 处理，这里只负责外观、悬停和打开态高亮。
class TheaterMenuTrigger extends StatefulWidget {
  const TheaterMenuTrigger({
    super.key,
    required this.tooltip,
    required this.open,
    this.icon,
    this.label,
    this.active = false,
  });

  final String tooltip;
  final bool open;
  final IconData? icon;
  final String? label;
  final bool active;

  @override
  State<TheaterMenuTrigger> createState() => _TheaterMenuTriggerState();
}

class _TheaterMenuTriggerState extends State<TheaterMenuTrigger> {
  bool _hovering = false;

  @override
  Widget build(BuildContext context) {
    final color = widget.active || widget.open
        ? TheaterColors.accent
        : TheaterColors.ink;
    final text = widget.label;
    return Tooltip(
      message: widget.tooltip,
      child: MouseRegion(
        cursor: SystemMouseCursors.click,
        onEnter: (_) => setState(() => _hovering = true),
        onExit: (_) => setState(() => _hovering = false),
        child: AnimatedContainer(
          duration: const Duration(milliseconds: 120),
          curve: Curves.easeOut,
          height: 34,
          padding: const EdgeInsets.symmetric(horizontal: 8),
          decoration: BoxDecoration(
            color: widget.open || _hovering
                ? const Color(0x1FEDEAE3)
                : Colors.transparent,
            borderRadius: BorderRadius.circular(8),
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              if (widget.icon != null)
                Icon(widget.icon, size: 19, color: color),
              if (widget.icon != null && text != null && text.isNotEmpty)
                const SizedBox(width: 5),
              if (text != null && text.isNotEmpty)
                Text(text, style: TheaterText.control.copyWith(color: color)),
            ],
          ),
        ),
      ),
    );
  }
}

/// 剧场文字按钮。
class TheaterTextAction extends StatelessWidget {
  const TheaterTextAction({
    super.key,
    required this.label,
    this.onPressed,
    this.active = false,
  });

  final String label;
  final VoidCallback? onPressed;
  final bool active;

  @override
  Widget build(BuildContext context) {
    final enabled = onPressed != null;
    final color = !enabled
        ? TheaterColors.muted.withValues(alpha: 0.45)
        : active
        ? TheaterColors.accent
        : TheaterColors.ink;

    return TextButton(
      onPressed: onPressed,
      style: TextButton.styleFrom(
        foregroundColor: color,
        overlayColor: const Color(0x1FEDEAE3),
        padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 8),
        minimumSize: Size.zero,
        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
        textStyle: TheaterText.control,
        shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.sm),
      ),
      child: Text(label),
    );
  }
}

String formatPlaybackTime(Duration value) {
  final total = value.inSeconds;
  final hours = total ~/ 3600;
  final minutes = (total % 3600) ~/ 60;
  final seconds = total % 60;
  if (hours > 0) {
    return '$hours:${minutes.toString().padLeft(2, '0')}:'
        '${seconds.toString().padLeft(2, '0')}';
  }
  return '${minutes.toString().padLeft(2, '0')}:'
      '${seconds.toString().padLeft(2, '0')}';
}
