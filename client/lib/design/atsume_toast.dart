import 'dart:async';

import 'package:material_ui/material_ui.dart';

import 'tokens.dart';

/// 浮层提示的语气，只影响图标和图标底色。
enum AtsumeToastTone { info, success, warning, error }

/// 应用级浮层提示。
///
/// 为什么不用 `ScaffoldMessenger`：设置页是 `showDialog` 弹出来的，
/// SnackBar 会挂到页面根部的 Scaffold 上，实际显示在遮罩和对话框下面，
/// 用户只能看到一条被压暗的提示。这里直接插到根 Overlay 的末尾，
/// 永远位于对话框之上。
///
/// 同一时间只保留一条提示：新提示会替换旧提示，不会叠成一列。
class AtsumeToast {
  AtsumeToast._();

  static OverlayEntry? _current;

  static void show(
    BuildContext context,
    String message, {
    AtsumeToastTone tone = AtsumeToastTone.success,
    Duration duration = const Duration(seconds: 3),
  }) {
    final overlay = Overlay.maybeOf(context, rootOverlay: true);
    if (overlay == null) {
      return;
    }
    dismiss();

    late final OverlayEntry entry;
    entry = OverlayEntry(
      builder: (_) => _ToastLayer(
        message: message,
        tone: tone,
        duration: duration,
        onFinished: () {
          if (identical(_current, entry)) {
            _current = null;
          }
          if (entry.mounted) {
            entry.remove();
          }
        },
      ),
    );
    _current = entry;
    overlay.insert(entry);
  }

  /// 立即移除当前提示，用于页面关闭或新提示替换。
  static void dismiss() {
    final current = _current;
    _current = null;
    if (current != null && current.mounted) {
      current.remove();
    }
  }
}

class _ToastLayer extends StatefulWidget {
  const _ToastLayer({
    required this.message,
    required this.tone,
    required this.duration,
    required this.onFinished,
  });

  final String message;
  final AtsumeToastTone tone;
  final Duration duration;
  final VoidCallback onFinished;

  @override
  State<_ToastLayer> createState() => _ToastLayerState();
}

class _ToastLayerState extends State<_ToastLayer>
    with SingleTickerProviderStateMixin {
  late final AnimationController _controller = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 150),
    reverseDuration: const Duration(milliseconds: 120),
  );
  late final Animation<double> _fade = CurvedAnimation(
    parent: _controller,
    curve: Curves.easeOut,
    reverseCurve: Curves.easeIn,
  );
  late final Animation<Offset> _slide = Tween<Offset>(
    begin: const Offset(0, 0.12),
    end: Offset.zero,
  ).animate(CurvedAnimation(parent: _controller, curve: Curves.easeOutCubic));
  Timer? _holdTimer;

  /// 系统开启「减少动效」时不再做位移和淡入，只保留停留时间。
  bool get _reduceMotion => WidgetsBinding
      .instance
      .platformDispatcher
      .accessibilityFeatures
      .disableAnimations;

  @override
  void initState() {
    super.initState();
    unawaited(_start());
  }

  Future<void> _start() async {
    if (_reduceMotion) {
      _controller.value = 1;
    } else {
      await _controller.forward();
    }
    if (!mounted) {
      return;
    }
    // 停留期间不主动调度帧，避免和页面动画互相牵制。
    _holdTimer = Timer(widget.duration, () async {
      if (!mounted) {
        return;
      }
      if (_reduceMotion) {
        widget.onFinished();
        return;
      }
      await _controller.reverse();
      if (mounted) {
        widget.onFinished();
      }
    });
  }

  @override
  void dispose() {
    _holdTimer?.cancel();
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final card = _ToastCard(message: widget.message, tone: widget.tone);
    return Positioned(
      left: 0,
      right: 0,
      bottom: 44,
      child: IgnorePointer(
        child: SafeArea(
          top: false,
          child: Center(
            child: _reduceMotion
                ? card
                : FadeTransition(
                    opacity: _fade,
                    child: SlideTransition(position: _slide, child: card),
                  ),
          ),
        ),
      ),
    );
  }
}

/// 一条提示的语气配色。深色和浅色主题各有一套，保证在两种底色上都够清楚。
class _ToneStyle {
  const _ToneStyle({
    required this.icon,
    required this.light,
    required this.dark,
  });

  final IconData icon;
  final Color light;
  final Color dark;
}

class _ToastCard extends StatelessWidget {
  const _ToastCard({required this.message, required this.tone});

  final String message;
  final AtsumeToastTone tone;

  static const Map<AtsumeToastTone, _ToneStyle> _styles =
      <AtsumeToastTone, _ToneStyle>{
        AtsumeToastTone.info: _ToneStyle(
          icon: Icons.info_outline_rounded,
          light: Color(0xFF2B4A6F),
          dark: Color(0xFFA9C4DE),
        ),
        AtsumeToastTone.success: _ToneStyle(
          icon: Icons.check_rounded,
          light: Color(0xFF2F6B4F),
          dark: Color(0xFF8FC9A6),
        ),
        AtsumeToastTone.warning: _ToneStyle(
          icon: Icons.warning_amber_rounded,
          light: Color(0xFF9A5B2E),
          dark: Color(0xFFE0A17A),
        ),
        AtsumeToastTone.error: _ToneStyle(
          icon: Icons.error_outline_rounded,
          light: Color(0xFF8C3B36),
          dark: Color(0xFFE6B3AE),
        ),
      };

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors =
        theme.extension<AtsumeColors>() ??
        AtsumeColors.fromPalette(AtsumePalette.light);
    final dark = theme.brightness == Brightness.dark;
    final style = _styles[tone]!;
    final toneColor = dark ? style.dark : style.light;

    final surface = dark ? const Color(0xFF1B1E23) : const Color(0xFFFCFCF9);
    final border = dark ? const Color(0x2BEDEAE3) : const Color(0xFFDCDDD6);

    return Semantics(
      liveRegion: true,
      container: true,
      label: message,
      // 必须自己包一层 Material：Overlay 里没有 Material 祖先时，
      // debug 版会给文字画上黄黑双下划线，正式版没有但测试和调试会看到。
      child: Material(
        type: MaterialType.transparency,
        child: Container(
          constraints: const BoxConstraints(maxWidth: 460),
          margin: const EdgeInsets.symmetric(horizontal: 24),
          padding: const EdgeInsets.fromLTRB(12, 8, 12, 8),
          decoration: BoxDecoration(
            color: surface,
            borderRadius: BorderRadius.circular(10),
            border: Border.all(color: border),
            boxShadow: dark
                ? const <BoxShadow>[
                    BoxShadow(
                      color: Color(0x8C000000),
                      blurRadius: 24,
                      offset: Offset(0, 8),
                    ),
                  ]
                : const <BoxShadow>[
                    BoxShadow(
                      color: Color(0x0F15181B),
                      blurRadius: 3,
                      offset: Offset(0, 1),
                    ),
                    BoxShadow(
                      color: Color(0x2B15181B),
                      blurRadius: 20,
                      offset: Offset(0, 6),
                    ),
                  ],
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.center,
            children: <Widget>[
              Container(
                width: 24,
                height: 24,
                decoration: BoxDecoration(
                  color: toneColor.withValues(alpha: dark ? 0.18 : 0.10),
                  borderRadius: BorderRadius.circular(7),
                ),
                child: Icon(style.icon, size: 16, color: toneColor),
              ),
              const SizedBox(width: 9),
              Flexible(
                child: Text(
                  message,
                  style: TextStyle(
                    fontFamily: AtsumeFonts.body,
                    fontFamilyFallback: AtsumeFonts.bodyFallback,
                    fontSize: 13,
                    height: 1.45,
                    letterSpacing: 0.1,
                    color: colors.ink,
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
