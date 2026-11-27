import 'dart:async';

import 'package:flutter/services.dart'
    show KeyDownEvent, KeyEvent, KeyRepeatEvent, LogicalKeyboardKey;
import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../controller/player_danmaku_controller.dart';
import '../controller/theater_chrome_controller.dart';
import '../theater_style.dart';
import 'danmaku_glyph.dart';
import 'theater_controls.dart';

/// 弹幕设置入口：底栏「弹幕开关」旁边的小图标，点击展开悬浮面板。
///
/// 交互沿用 B 站播放器和 Kazumi 的成熟方案：开关和设置是两个相邻按钮，
/// 设置项就近展开，不跳页、不收起控件。
class TheaterDanmakuControl extends StatefulWidget {
  const TheaterDanmakuControl({
    super.key,
    required this.danmaku,
    required this.onOpenSource,
  });

  final PlayerDanmakuController danmaku;

  /// 打开完整的弹幕源选择弹窗（搜索番剧、切换分集）。
  final VoidCallback onOpenSource;

  @override
  State<TheaterDanmakuControl> createState() => _TheaterDanmakuControlState();
}

class _TheaterDanmakuControlState extends State<TheaterDanmakuControl> {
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
    // 面板打开时页面被销毁，解掉控件暂停，避免底部栏再也不自动隐藏。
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
              // 底栏按钮靠近右侧，面板统一从触发器右缘向左展开。
              targetAnchor: Alignment.topRight,
              followerAnchor: Alignment.bottomRight,
              offset: const Offset(0, -10),
              child: TweenAnimationBuilder<double>(
                tween: Tween<double>(begin: 0.96, end: 1),
                duration: const Duration(milliseconds: 140),
                curve: Curves.easeOutCubic,
                builder: (context, value, child) => Transform.scale(
                  alignment: Alignment.bottomRight,
                  scale: value,
                  child: Opacity(
                    opacity: ((value - 0.96) / 0.04).clamp(0.0, 1.0),
                    child: child,
                  ),
                ),
                child: _DanmakuPanel(
                  danmaku: widget.danmaku,
                  onOpenSource: () {
                    _close();
                    widget.onOpenSource();
                  },
                ),
              ),
            ),
          ],
        );
      },
      child: CompositedTransformTarget(
        link: _link,
        child: TheaterIconAction(
          iconBuilder: (enabled) =>
              DanmakuSettingsGlyph(active: _open, dimmed: !enabled),
          tooltip: '弹幕设置',
          active: _open,
          onPressed: _toggle,
        ),
      ),
    );
  }
}

/// 深色悬浮面板的公共外观，与画质菜单、音量面板保持同一层。
BoxDecoration _panelDecoration() {
  return BoxDecoration(
    color: const Color(0xFA121519),
    borderRadius: BorderRadius.circular(10),
    border: Border.all(color: const Color(0x26EDEAE3)),
    boxShadow: const <BoxShadow>[
      BoxShadow(
        color: Color(0x8C000000),
        blurRadius: 28,
        offset: Offset(0, 12),
      ),
    ],
  );
}

/// 面板里的文字样式，只在本文件内使用。
abstract final class _PanelText {
  static const TextStyle title = TextStyle(
    fontFamily: AtsumeFonts.body,
    fontFamilyFallback: AtsumeFonts.bodyFallback,
    fontSize: 14,
    height: 1.2,
    letterSpacing: 0.2,
    fontWeight: FontWeight.w600,
    color: TheaterColors.ink,
  );

  static const TextStyle section = TextStyle(
    fontFamily: AtsumeFonts.mono,
    fontFamilyFallback: AtsumeFonts.monoFallback,
    fontSize: 10.5,
    height: 1.3,
    fontWeight: FontWeight.w500,
    letterSpacing: 1.3,
    color: Color(0xFFB4BAC1),
  );

  static const TextStyle rowLabel = TextStyle(
    fontFamily: AtsumeFonts.body,
    fontFamilyFallback: AtsumeFonts.bodyFallback,
    fontSize: 12.3,
    height: 1.2,
    letterSpacing: 0.2,
    color: Color(0xE6EDEAE3),
  );

  /// 数值用等宽字体加数字等宽特性，拖动滑杆时不会左右抖动。
  static final TextStyle value = TextStyle(
    fontFamily: AtsumeFonts.mono,
    fontFamilyFallback: AtsumeFonts.monoFallback,
    fontSize: 11.5,
    height: 1.2,
    letterSpacing: 0.2,
    color: TheaterColors.accent,
    fontFeatures: const <FontFeature>[FontFeature.tabularFigures()],
  );

  static const TextStyle hint = TextStyle(
    fontFamily: AtsumeFonts.body,
    fontFamilyFallback: AtsumeFonts.bodyFallback,
    fontSize: 11,
    height: 1.5,
    color: TheaterColors.muted,
  );
}

class _DanmakuPanel extends StatelessWidget {
  const _DanmakuPanel({required this.danmaku, required this.onOpenSource});

  final PlayerDanmakuController danmaku;
  final VoidCallback onOpenSource;

  @override
  Widget build(BuildContext context) {
    return Material(
      type: MaterialType.transparency,
      child: AnimatedBuilder(
        animation: danmaku,
        builder: (context, _) {
          return Container(
            key: const Key('danmaku-settings-panel'),
            width: 322,
            padding: const EdgeInsets.fromLTRB(20, 18, 20, 18),
            decoration: _panelDecoration(),
            // 窗口压得很矮时面板不能顶出屏幕，超出的部分滚动查看。
            child: ConstrainedBox(
              constraints: BoxConstraints(
                maxHeight: MediaQuery.sizeOf(context).height * 0.72,
              ),
              child: SingleChildScrollView(
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: <Widget>[
                    Row(
                      children: <Widget>[
                        const Text('弹幕设置', style: _PanelText.title),
                        const Spacer(),
                        _PanelSwitch(
                          key: const ValueKey<String>('danmaku-enabled'),
                          value: danmaku.enabled,
                          onChanged: danmaku.setEnabled,
                        ),
                      ],
                    ),
                    if (danmaku.error != null && danmaku.error!.isNotEmpty) ...[
                      const SizedBox(height: 8),
                      Text(
                        danmaku.error!,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: _PanelText.hint.copyWith(
                          color: const Color(0xFFE6B3AE),
                        ),
                      ),
                    ],
                    const SizedBox(height: 20),
                    const Text('显示效果', style: _PanelText.section),
                    const SizedBox(height: 4),
                    _PanelSliderRow(
                      sliderKey: const ValueKey<String>('danmaku-font-size'),
                      label: '字号',
                      valueLabel: '${danmaku.fontSize.round()}',
                      value: danmaku.fontSize,
                      min: 14,
                      max: 28,
                      divisions: 14,
                      onChanged: danmaku.setFontSize,
                    ),
                    _PanelSliderRow(
                      sliderKey: const ValueKey<String>('danmaku-opacity'),
                      label: '不透明度',
                      valueLabel: '${(danmaku.opacity * 100).round()}%',
                      value: danmaku.opacity,
                      min: 0.3,
                      max: 1,
                      divisions: 14,
                      onChanged: danmaku.setOpacity,
                    ),
                    _PanelSliderRow(
                      sliderKey: const ValueKey<String>('danmaku-area'),
                      label: '显示区域',
                      valueLabel: '${(danmaku.displayArea * 100).round()}%',
                      value: danmaku.displayArea,
                      min: 0.4,
                      max: 1,
                      divisions: 12,
                      onChanged: danmaku.setDisplayArea,
                    ),
                    _PanelSliderRow(
                      sliderKey: const ValueKey<String>('danmaku-duration'),
                      label: '停留时间',
                      valueLabel: '${danmaku.durationSeconds.round()} 秒',
                      value: danmaku.durationSeconds,
                      min: 5,
                      max: 16,
                      divisions: 11,
                      onChanged: danmaku.setDuration,
                    ),
                    const SizedBox(height: 18),
                    const Text('弹幕类型', style: _PanelText.section),
                    const SizedBox(height: 8),
                    Row(
                      children: <Widget>[
                        _PanelChip(
                          key: const ValueKey<String>('danmaku-type-scroll'),
                          label: '滚动',
                          selected: !danmaku.hideScroll,
                          onTap: () =>
                              danmaku.setHideScroll(!danmaku.hideScroll),
                        ),
                        const SizedBox(width: 8),
                        _PanelChip(
                          key: const ValueKey<String>('danmaku-type-top'),
                          label: '顶部',
                          selected: !danmaku.hideTop,
                          onTap: () => danmaku.setHideTop(!danmaku.hideTop),
                        ),
                        const SizedBox(width: 8),
                        _PanelChip(
                          key: const ValueKey<String>('danmaku-type-bottom'),
                          label: '底部',
                          selected: !danmaku.hideBottom,
                          onTap: () =>
                              danmaku.setHideBottom(!danmaku.hideBottom),
                        ),
                      ],
                    ),
                    const SizedBox(height: 28),
                    Row(
                      children: <Widget>[
                        const Text('弹幕来源', style: _PanelText.section),
                        const Spacer(),
                        _PanelLink(label: '搜索分集…', onTap: onOpenSource),
                      ],
                    ),
                    const SizedBox(height: 8),
                    _SourceRow(danmaku: danmaku),
                  ],
                ),
              ),
            ),
          );
        },
      ),
    );
  }
}

/// 来源胶囊：当前源高亮，点击切换；没有可用源时给一句说明。
class _SourceRow extends StatelessWidget {
  const _SourceRow({required this.danmaku});

  final PlayerDanmakuController danmaku;

  @override
  Widget build(BuildContext context) {
    final sources = danmaku.sources.where((source) => source.enabled).toList();
    if (sources.isEmpty) {
      return Text(
        danmaku.loading ? '正在读取弹幕源…' : '没有可用的弹幕源',
        style: _PanelText.hint,
      );
    }
    return Wrap(
      spacing: 8,
      runSpacing: 8,
      children: <Widget>[
        for (final source in sources)
          _PanelChip(
            key: ValueKey<String>('danmaku-source-${source.id}'),
            label: source.name,
            selected: source.id == danmaku.sourceId,
            onTap: () => unawaited(danmaku.selectSource(source.id)),
          ),
      ],
    );
  }
}

/// 右侧的小号开关：开关状态用金色轨道表示，不抢标题的注意力。
class _PanelSwitch extends StatelessWidget {
  const _PanelSwitch({super.key, required this.value, required this.onChanged});

  final bool value;
  final ValueChanged<bool> onChanged;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      toggled: value,
      button: true,
      label: '显示弹幕',
      child: MouseRegion(
        cursor: SystemMouseCursors.click,
        child: InkWell(
          onTap: () => onChanged(!value),
          borderRadius: BorderRadius.circular(999),
          splashFactory: NoSplash.splashFactory,
          hoverColor: Colors.transparent,
          focusColor: const Color(0x337FA9D0),
          overlayColor: const WidgetStatePropertyAll<Color>(Colors.transparent),
          child: AnimatedContainer(
            duration: const Duration(milliseconds: 150),
            curve: Curves.easeOutCubic,
            width: 38,
            height: 20,
            padding: const EdgeInsets.all(2),
            decoration: BoxDecoration(
              color: value ? TheaterColors.accent : const Color(0x3DEDEAE3),
              borderRadius: BorderRadius.circular(999),
            ),
            child: AnimatedAlign(
              duration: const Duration(milliseconds: 150),
              curve: Curves.easeOutCubic,
              alignment: value ? Alignment.centerRight : Alignment.centerLeft,
              child: Container(
                width: 16,
                height: 16,
                decoration: BoxDecoration(
                  color: value
                      ? TheaterColors.background
                      : const Color(0xFFD5D9DE),
                  shape: BoxShape.circle,
                  boxShadow: const <BoxShadow>[
                    BoxShadow(color: Color(0x59000000), blurRadius: 3),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// 类型和来源共用的小胶囊，选中用半透明金色底，避免整块金色太吵。
class _PanelChip extends StatefulWidget {
  const _PanelChip({
    super.key,
    required this.label,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  State<_PanelChip> createState() => _PanelChipState();
}

class _PanelChipState extends State<_PanelChip> {
  bool _hovering = false;

  @override
  Widget build(BuildContext context) {
    final selected = widget.selected;
    final background = selected
        ? const Color(0x2E7FA9D0)
        : _hovering
        ? const Color(0x14EDEAE3)
        : Colors.transparent;
    final border = selected
        ? const Color(0x9E7FA9D0)
        : _hovering
        ? const Color(0x4DEDEAE3)
        : const Color(0x3AEDEAE3);
    final textColor = selected
        ? const Color(0xFFCFE1F2)
        : _hovering
        ? TheaterColors.ink
        : const Color(0xC4EDEAE3);

    return Semantics(
      selected: selected,
      button: true,
      child: MouseRegion(
        cursor: SystemMouseCursors.click,
        onEnter: (_) => setState(() => _hovering = true),
        onExit: (_) => setState(() => _hovering = false),
        child: InkWell(
          onTap: widget.onTap,
          borderRadius: BorderRadius.circular(6),
          splashFactory: NoSplash.splashFactory,
          hoverColor: Colors.transparent,
          focusColor: const Color(0x1FEDEAE3),
          overlayColor: const WidgetStatePropertyAll<Color>(Colors.transparent),
          child: AnimatedContainer(
            duration: const Duration(milliseconds: 120),
            curve: Curves.easeOut,
            height: 28,
            padding: const EdgeInsets.symmetric(horizontal: 12),
            alignment: Alignment.center,
            decoration: BoxDecoration(
              color: background,
              borderRadius: BorderRadius.circular(6),
              border: Border.all(color: border),
            ),
            child: Text(
              widget.label,
              style: _PanelText.rowLabel.copyWith(
                fontSize: 11.5,
                color: textColor,
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// 打开完整弹幕源弹窗的文字入口。
class _PanelLink extends StatefulWidget {
  const _PanelLink({required this.label, required this.onTap});

  final String label;
  final VoidCallback onTap;

  @override
  State<_PanelLink> createState() => _PanelLinkState();
}

class _PanelLinkState extends State<_PanelLink> {
  bool _hovering = false;

  @override
  Widget build(BuildContext context) {
    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => setState(() => _hovering = true),
      onExit: (_) => setState(() => _hovering = false),
      child: InkWell(
        onTap: widget.onTap,
        borderRadius: BorderRadius.circular(6),
        splashFactory: NoSplash.splashFactory,
        hoverColor: Colors.transparent,
        focusColor: const Color(0x1FEDEAE3),
        overlayColor: const WidgetStatePropertyAll<Color>(Colors.transparent),
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 3),
          child: Text(
            widget.label,
            style: _PanelText.rowLabel.copyWith(
              fontSize: 11.5,
              color: _hovering
                  ? TheaterColors.accentHover
                  : const Color(0xFFA8AEB6),
            ),
          ),
        ),
      ),
    );
  }
}

/// 深色面板里的滑杆行：左侧标题、右侧当前值、下方细滑杆。
///
/// 没有直接用 Material [Slider]：默认滑杆两端带内边距、轨道和滑块也偏粗，
/// 放在 322 宽的深色面板里比例失衡。这里复用音量面板的画法，
/// 自己画 4px 轨道和 14px 滑块，并补上键盘左右键调整。
class _PanelSliderRow extends StatefulWidget {
  const _PanelSliderRow({
    required this.sliderKey,
    required this.label,
    required this.valueLabel,
    required this.value,
    required this.min,
    required this.max,
    required this.divisions,
    required this.onChanged,
  });

  final Key sliderKey;
  final String label;
  final String valueLabel;
  final double value;
  final double min;
  final double max;
  final int divisions;
  final ValueChanged<double> onChanged;

  @override
  State<_PanelSliderRow> createState() => _PanelSliderRowState();
}

class _PanelSliderRowState extends State<_PanelSliderRow> {
  bool _hovering = false;
  bool _focused = false;

  double get _step => (widget.max - widget.min) / widget.divisions;

  double get _ratio =>
      ((widget.value - widget.min) / (widget.max - widget.min)).clamp(0.0, 1.0);

  /// 轨道贯穿内容列，滑块在两端会各探出半个身位；
  /// 面板左右各有 20px 内边距，这点探出正好落进内边距里，不会顶到描边。
  void _updateFrom(Offset localPosition, double width) {
    if (width <= 0) {
      return;
    }
    final ratio = (localPosition.dx / width).clamp(0.0, 1.0);
    final raw = widget.min + ratio * (widget.max - widget.min);
    // 吸附档位后会带浮点误差，收敛到四位小数再交给控制器。
    final snapped = double.parse(
      ((raw / _step).round() * _step).toStringAsFixed(4),
    );
    widget.onChanged(snapped.clamp(widget.min, widget.max));
  }

  void _nudge(int direction) {
    final next = (widget.value + _step * direction).clamp(
      widget.min,
      widget.max,
    );
    widget.onChanged(next);
  }

  KeyEventResult _onKey(FocusNode node, KeyEvent event) {
    if (event is! KeyDownEvent && event is! KeyRepeatEvent) {
      return KeyEventResult.ignored;
    }
    switch (event.logicalKey) {
      case LogicalKeyboardKey.arrowRight:
      case LogicalKeyboardKey.arrowUp:
        _nudge(1);
        return KeyEventResult.handled;
      case LogicalKeyboardKey.arrowLeft:
      case LogicalKeyboardKey.arrowDown:
        _nudge(-1);
        return KeyEventResult.handled;
      case LogicalKeyboardKey.home:
        widget.onChanged(widget.min);
        return KeyEventResult.handled;
      case LogicalKeyboardKey.end:
        widget.onChanged(widget.max);
        return KeyEventResult.handled;
    }
    return KeyEventResult.ignored;
  }

  @override
  Widget build(BuildContext context) {
    final active = _hovering || _focused;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: <Widget>[
        Padding(
          padding: const EdgeInsets.only(top: 9),
          child: Row(
            children: <Widget>[
              Text(widget.label, style: _PanelText.rowLabel),
              const Spacer(),
              Text(widget.valueLabel, style: _PanelText.value),
            ],
          ),
        ),
        Focus(
          onKeyEvent: _onKey,
          onFocusChange: (value) => setState(() => _focused = value),
          child: MouseRegion(
            cursor: SystemMouseCursors.click,
            onEnter: (_) => setState(() => _hovering = true),
            onExit: (_) => setState(() => _hovering = false),
            child: LayoutBuilder(
              builder: (context, constraints) {
                final width = constraints.maxWidth;
                final thumbSize = active ? 16.0 : 14.0;
                final thumbLeft = width * _ratio - thumbSize / 2;
                return GestureDetector(
                  key: widget.sliderKey,
                  behavior: HitTestBehavior.opaque,
                  onTapDown: (details) =>
                      _updateFrom(details.localPosition, width),
                  onHorizontalDragStart: (details) =>
                      _updateFrom(details.localPosition, width),
                  onHorizontalDragUpdate: (details) =>
                      _updateFrom(details.localPosition, width),
                  child: Semantics(
                    slider: true,
                    label: widget.label,
                    value: widget.valueLabel,
                    child: SizedBox(
                      height: 24,
                      child: Stack(
                        clipBehavior: Clip.none,
                        children: <Widget>[
                          // 未选轨道
                          Positioned(
                            left: 0,
                            right: 0,
                            top: 10,
                            height: 4,
                            child: DecoratedBox(
                              decoration: BoxDecoration(
                                color: const Color(0x3DEDEAE3),
                                borderRadius: BorderRadius.circular(999),
                              ),
                            ),
                          ),
                          // 已选轨道
                          Positioned(
                            left: 0,
                            top: 10,
                            width: width * _ratio,
                            height: 4,
                            child: DecoratedBox(
                              decoration: BoxDecoration(
                                color: TheaterColors.accent,
                                borderRadius: BorderRadius.circular(999),
                              ),
                            ),
                          ),
                          // 键盘聚焦时给滑块加一圈晕，鼠标悬停不需要
                          if (_focused)
                            Positioned(
                              left: width * _ratio - 11,
                              top: 1,
                              child: Container(
                                width: 22,
                                height: 22,
                                decoration: const BoxDecoration(
                                  color: Color(0x337FA9D0),
                                  shape: BoxShape.circle,
                                ),
                              ),
                            ),
                          // 滑块
                          Positioned(
                            left: thumbLeft,
                            top: (24 - thumbSize) / 2,
                            child: AnimatedContainer(
                              duration: const Duration(milliseconds: 120),
                              width: thumbSize,
                              height: thumbSize,
                              decoration: const BoxDecoration(
                                color: TheaterColors.ink,
                                shape: BoxShape.circle,
                                boxShadow: <BoxShadow>[
                                  BoxShadow(
                                    color: Color(0x73000000),
                                    blurRadius: 4,
                                    offset: Offset(0, 1),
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
              },
            ),
          ),
        ),
      ],
    );
  }
}
