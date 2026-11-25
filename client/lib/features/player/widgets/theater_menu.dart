import 'package:flutter/services.dart'
    show KeyDownEvent, KeyEvent, LogicalKeyboardKey;
import 'package:material_ui/material_ui.dart';

import '../controller/theater_chrome_controller.dart';
import '../theater_style.dart';

/// 一条弹出菜单项。
///
/// `detail` 用于超分档位这类需要一句说明的选项，其余菜单留空即可。
class TheaterMenuEntry<T> {
  const TheaterMenuEntry({
    required this.value,
    required this.label,
    this.detail,
    this.selected = false,
    this.enabled = true,
  });

  final T value;
  final String label;
  final String? detail;
  final bool selected;
  final bool enabled;
}

/// 剧场弹出菜单。
///
/// 不使用 Flutter 默认的 [PopupMenuButton]：默认实现带缩放和位移动画，
/// 叠在视频画面上会显得跳；这里改成深色实底、80ms 淡入、选中项右侧打勾。
class TheaterMenu<T> extends StatefulWidget {
  const TheaterMenu({
    super.key,
    required this.entries,
    required this.onSelected,
    required this.triggerBuilder,
    this.title,
    this.width = 240,
  });

  final List<TheaterMenuEntry<T>> entries;
  final ValueChanged<T> onSelected;
  final Widget Function(BuildContext context, bool open) triggerBuilder;
  final String? title;
  final double width;

  @override
  State<TheaterMenu<T>> createState() => _TheaterMenuState<T>();
}

class _TheaterMenuState<T> extends State<TheaterMenu<T>> {
  final LayerLink _link = LayerLink();
  final OverlayPortalController _portal = OverlayPortalController();
  bool _open = false;
  TheaterChromeController? _chrome;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _chrome = TheaterChromeScope.maybeOf(context);
  }

  @override
  void dispose() {
    // 页面在菜单打开时被销毁，控件控制器也要解除暂停，避免计时器永远不恢复。
    if (_open) {
      _chrome?.setMenuOpen(false);
    }
    super.dispose();
  }

  void _toggle() {
    final next = !_open;
    setState(() => _open = next);
    _chrome?.setMenuOpen(next);
    if (next) {
      _portal.show();
    } else {
      _portal.hide();
    }
  }

  void _close() {
    if (!_open) {
      return;
    }
    setState(() => _open = false);
    _chrome?.setMenuOpen(false);
    _portal.hide();
  }

  @override
  Widget build(BuildContext context) {
    return OverlayPortal(
      controller: _portal,
      overlayChildBuilder: (context) {
        return Stack(
          children: <Widget>[
            Positioned.fill(
              child: GestureDetector(
                behavior: HitTestBehavior.opaque,
                onTap: _close,
              ),
            ),
            CompositedTransformFollower(
              link: _link,
              showWhenUnlinked: false,
              // 菜单向右展开会顶到窗口边缘，统一从触发器右缘向左展开。
              targetAnchor: Alignment.topRight,
              followerAnchor: Alignment.bottomRight,
              offset: const Offset(0, -10),
              child: _MenuCard<T>(
                title: widget.title,
                entries: widget.entries,
                width: widget.width,
                onClose: _close,
                onSelected: (value) {
                  _close();
                  widget.onSelected(value);
                },
              ),
            ),
          ],
        );
      },
      child: CompositedTransformTarget(
        link: _link,
        child: GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTap: _toggle,
          child: widget.triggerBuilder(context, _open),
        ),
      ),
    );
  }
}

class _MenuCard<T> extends StatefulWidget {
  const _MenuCard({
    required this.title,
    required this.entries,
    required this.width,
    required this.onClose,
    required this.onSelected,
  });

  final String? title;
  final List<TheaterMenuEntry<T>> entries;
  final double width;
  final VoidCallback onClose;
  final ValueChanged<T> onSelected;

  @override
  State<_MenuCard<T>> createState() => _MenuCardState<T>();
}

class _MenuCardState<T> extends State<_MenuCard<T>> {
  late int _focusIndex = _initialIndex();
  final FocusNode _focusNode = FocusNode(debugLabel: '剧场菜单');

  @override
  void initState() {
    super.initState();
    // 弹出层每次打开都是新状态，主动抢焦点，键盘上下键和回车才能直接操作菜单。
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) {
        _focusNode.requestFocus();
      }
    });
  }

  @override
  void dispose() {
    _focusNode.dispose();
    super.dispose();
  }

  int _initialIndex() {
    final selected = widget.entries.indexWhere(
      (entry) => entry.selected && entry.enabled,
    );
    if (selected >= 0) {
      return selected;
    }
    final first = widget.entries.indexWhere((entry) => entry.enabled);
    return first < 0 ? 0 : first;
  }

  void _moveFocus(int delta) {
    if (widget.entries.isEmpty) {
      return;
    }
    setState(() {
      var next = _focusIndex;
      for (var attempt = 0; attempt < widget.entries.length; attempt++) {
        next = (next + delta) % widget.entries.length;
        if (widget.entries[next].enabled) {
          _focusIndex = next;
          return;
        }
      }
    });
  }

  void _activateFocused() {
    if (widget.entries.isEmpty) {
      return;
    }
    final entry = widget.entries[_focusIndex];
    if (entry.enabled) {
      widget.onSelected(entry.value);
    }
  }

  KeyEventResult _onKey(FocusNode node, KeyEvent event) {
    if (event is! KeyDownEvent) {
      return KeyEventResult.ignored;
    }
    final key = event.logicalKey;
    if (key == LogicalKeyboardKey.arrowDown) {
      _moveFocus(1);
      return KeyEventResult.handled;
    }
    if (key == LogicalKeyboardKey.arrowUp) {
      _moveFocus(-1);
      return KeyEventResult.handled;
    }
    if (key == LogicalKeyboardKey.enter || key == LogicalKeyboardKey.space) {
      _activateFocused();
      return KeyEventResult.handled;
    }
    if (key == LogicalKeyboardKey.escape) {
      widget.onClose();
      return KeyEventResult.handled;
    }
    return KeyEventResult.ignored;
  }

  @override
  Widget build(BuildContext context) {
    final heading = widget.title?.trim() ?? '';
    return TweenAnimationBuilder<double>(
      tween: Tween<double>(begin: 0, end: 1),
      duration: const Duration(milliseconds: 80),
      curve: Curves.easeOut,
      builder: (context, value, child) => Opacity(opacity: value, child: child),
      child: Focus(
        focusNode: _focusNode,
        onKeyEvent: _onKey,
        child: Container(
          width: widget.width,
          constraints: const BoxConstraints(maxHeight: 400),
          decoration: BoxDecoration(
            color: const Color(0xFA121519),
            borderRadius: BorderRadius.circular(10),
            border: Border.all(color: const Color(0x26EDEAE3)),
            boxShadow: const <BoxShadow>[
              BoxShadow(
                color: Color(0x66000000),
                blurRadius: 18,
                offset: Offset(0, 8),
              ),
            ],
          ),
          clipBehavior: Clip.antiAlias,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: <Widget>[
              if (heading.isNotEmpty)
                Padding(
                  padding: const EdgeInsets.fromLTRB(14, 12, 14, 8),
                  child: Text(
                    heading,
                    style: TheaterText.clock.copyWith(
                      fontSize: 10.5,
                      letterSpacing: 1.1,
                      color: TheaterColors.muted,
                    ),
                  ),
                ),
              Flexible(
                child: SingleChildScrollView(
                  padding: const EdgeInsets.symmetric(vertical: 5),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: <Widget>[
                      for (
                        var index = 0;
                        index < widget.entries.length;
                        index++
                      )
                        _MenuRow<T>(
                          entry: widget.entries[index],
                          highlighted: index == _focusIndex,
                          onTap: widget.entries[index].enabled
                              ? () => widget.onSelected(
                                  widget.entries[index].value,
                                )
                              : null,
                        ),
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

class _MenuRow<T> extends StatefulWidget {
  const _MenuRow({
    required this.entry,
    required this.highlighted,
    required this.onTap,
  });

  final TheaterMenuEntry<T> entry;
  final bool highlighted;
  final VoidCallback? onTap;

  @override
  State<_MenuRow<T>> createState() => _MenuRowState<T>();
}

class _MenuRowState<T> extends State<_MenuRow<T>> {
  bool _hovering = false;

  @override
  Widget build(BuildContext context) {
    final entry = widget.entry;
    final enabled = widget.onTap != null;
    final color = !enabled
        ? TheaterColors.muted.withValues(alpha: 0.45)
        : entry.selected
        ? TheaterColors.accent
        : TheaterColors.ink;

    return MouseRegion(
      onEnter: (_) => setState(() => _hovering = true),
      onExit: (_) => setState(() => _hovering = false),
      cursor: enabled ? SystemMouseCursors.click : SystemMouseCursors.basic,
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: widget.onTap,
        child: Container(
          color: (widget.highlighted || _hovering) && enabled
              ? const Color(0x14EDEAE3)
              : Colors.transparent,
          padding: EdgeInsets.fromLTRB(
            14,
            entry.detail == null ? 9 : 8,
            12,
            entry.detail == null ? 9 : 8,
          ),
          child: Row(
            children: <Widget>[
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisSize: MainAxisSize.min,
                  children: <Widget>[
                    Text(
                      entry.label,
                      style: TheaterText.control.copyWith(color: color),
                    ),
                    if (entry.detail != null) ...<Widget>[
                      const SizedBox(height: 2),
                      Text(
                        entry.detail!,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: TheaterText.clock.copyWith(
                          fontSize: 10.5,
                          height: 1.45,
                          color: TheaterColors.muted,
                        ),
                      ),
                    ],
                  ],
                ),
              ),
              if (entry.selected) ...<Widget>[
                const SizedBox(width: 8),
                const Icon(Icons.check, size: 15, color: TheaterColors.accent),
              ],
            ],
          ),
        ),
      ),
    );
  }
}
