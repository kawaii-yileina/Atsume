import 'package:material_ui/material_ui.dart';

import '../../design/tokens.dart';
import '../settings/download_settings_dialog.dart';
import 'brand_header.dart';

/// 站点主导航的页面标识。
///
/// 只列出真正有页面承接的入口；没有页面承接的入口不渲染，
/// 避免 Alpha 用户点到空白页，也避免用假跳转伪装完成度。
enum SiteSection {
  catalog('搜索'),
  gallery('图库'),
  discover('发现'),
  agent('AI 助手'),
  studio('脚本工坊'),
  mine('我的');

  const SiteSection(this.label);

  final String label;

  /// 当前实际渲染在顶栏的入口。
  ///
  /// AI 助手只有后端接口，客户端还没有页面，Alpha 阶段先隐藏；
  /// 等页面和成本治理完成后再加回来，而不是保留一个禁用按钮。
  static List<SiteSection> get visible => values
      .where((section) => section != SiteSection.agent)
      .toList(growable: false);
}

/// 站点顶栏：字标、主导航、搜索框。
class SiteTopBar extends StatelessWidget {
  const SiteTopBar({
    super.key,
    this.active = SiteSection.catalog,
    this.onNavigate,
    this.searchController,
    this.searchFocusNode,
    this.onSearch,
    this.searchHint = '搜索番剧、影视',
    this.showSearch = true,
    this.trailing,
  });

  final SiteSection active;
  final ValueChanged<SiteSection>? onNavigate;
  final TextEditingController? searchController;
  final FocusNode? searchFocusNode;
  final ValueChanged<String>? onSearch;
  final String searchHint;
  final bool showSearch;
  final Widget? trailing;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;

    return Container(
      height: 60,
      padding: const EdgeInsets.symmetric(horizontal: 40),
      decoration: BoxDecoration(
        color: colors.panel,
        border: Border(bottom: BorderSide(color: colors.strong)),
      ),
      child: LayoutBuilder(
        builder: (context, constraints) {
          // 1425 物理像素、150% 缩放的窗口逻辑宽度约 950；再窄就要压缩品牌和导航，
          // 否则搜索框会被挤到窗口外，设置按钮也会一起消失。
          final compact = constraints.maxWidth < 1350;
          return Row(
            children: <Widget>[
              SizedBox(
                width: compact ? 150 : 255,
                child: FittedBox(
                  fit: BoxFit.scaleDown,
                  alignment: Alignment.centerLeft,
                  child: BrandHeader(compact: compact),
                ),
              ),
              SizedBox(width: compact ? 14 : 28),
              _SiteNav(
                active: active,
                onNavigate: onNavigate,
                compact: compact,
              ),
              const SizedBox(width: 16),
              Expanded(
                child: Row(
                  children: <Widget>[
                    Expanded(
                      child: Align(
                        alignment: Alignment.centerLeft,
                        child: showSearch && searchController != null
                            ? ConstrainedBox(
                                constraints: BoxConstraints(
                                  maxWidth: compact ? 250 : 320,
                                ),
                                child: _SearchField(
                                  controller: searchController!,
                                  focusNode: searchFocusNode,
                                  onSearch: onSearch,
                                  hint: searchHint,
                                  width: double.infinity,
                                ),
                              )
                            : const SizedBox.shrink(),
                      ),
                    ),
                    if (trailing != null) ...<Widget>[
                      const SizedBox(width: 18),
                      trailing!,
                    ],
                    const SizedBox(width: 8),
                    const _SettingsButton(),
                  ],
                ),
              ),
            ],
          );
        },
      ),
    );
  }
}

class _SiteNav extends StatelessWidget {
  const _SiteNav({
    required this.active,
    this.onNavigate,
    required this.compact,
  });

  final SiteSection active;
  final ValueChanged<SiteSection>? onNavigate;
  final bool compact;

  @override
  Widget build(BuildContext context) {
    return Row(
      children: <Widget>[
        for (final section in SiteSection.visible) ...<Widget>[
          if (section != SiteSection.catalog) SizedBox(width: compact ? 8 : 18),
          _NavItem(
            label: section.label,
            selected: section == active,
            enabled: true,
            compact: compact,
            onTap: onNavigate == null ? null : () => onNavigate!(section),
          ),
        ],
      ],
    );
  }
}

class _NavItem extends StatelessWidget {
  const _NavItem({
    required this.label,
    required this.selected,
    required this.enabled,
    required this.compact,
    this.onTap,
  });

  final String label;
  final bool selected;
  final bool enabled;
  final bool compact;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    final text = Text(
      label,
      style: textTheme.labelLarge?.copyWith(
        fontSize: compact ? 12.5 : 13,
        fontWeight: selected ? FontWeight.w600 : FontWeight.w400,
        color: selected
            ? colors.accent
            : colors.muted.withValues(alpha: enabled ? 0.85 : 0.42),
      ),
    );

    final content = MouseRegion(
      cursor: enabled ? SystemMouseCursors.click : SystemMouseCursors.basic,
      child: InkWell(
        onTap: enabled ? onTap : null,
        hoverColor: Colors.transparent,
        borderRadius: AtsumeRadii.pill,
        child: AnimatedContainer(
          key: ValueKey<String>('site-nav-$label'),
          duration: AtsumeDurations.fast,
          padding: EdgeInsets.symmetric(
            horizontal: compact ? 10 : 14,
            vertical: 7,
          ),
          decoration: BoxDecoration(
            // 选中态只用一个软胶囊承载，不再叠加下划线；
            // 胶囊颜色与左侧筛选栏同一套强调色，保持全站语义一致。
            color: selected
                ? colors.accent.withValues(alpha: 0.10)
                : Colors.transparent,
            borderRadius: AtsumeRadii.pill,
          ),
          child: text,
        ),
      ),
    );

    if (enabled) {
      return content;
    }
    return Tooltip(message: '后续版本开放', child: content);
  }
}

class _SettingsButton extends StatelessWidget {
  const _SettingsButton();

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;

    return Tooltip(
      message: '设置',
      child: InkWell(
        onTap: () => showDownloadSettingsDialog(context),
        borderRadius: AtsumeRadii.md,
        child: Container(
          width: 34,
          height: 34,
          decoration: BoxDecoration(
            color: colors.ground,
            border: Border.all(color: colors.hairline),
            borderRadius: AtsumeRadii.md,
          ),
          alignment: Alignment.center,
          child: Icon(Icons.settings_outlined, size: 18, color: colors.ink),
        ),
      ),
    );
  }
}

class _SearchField extends StatefulWidget {
  const _SearchField({
    required this.controller,
    this.focusNode,
    this.onSearch,
    required this.hint,
    required this.width,
  });

  final TextEditingController controller;
  final FocusNode? focusNode;
  final ValueChanged<String>? onSearch;
  final String hint;
  final double width;

  @override
  State<_SearchField> createState() => _SearchFieldState();
}

class _SearchFieldState extends State<_SearchField> {
  late FocusNode _focusNode;
  bool _ownsFocusNode = false;
  bool _hovered = false;
  bool _focused = false;

  @override
  void initState() {
    super.initState();
    _attachFocusNode(widget.focusNode);
  }

  @override
  void didUpdateWidget(_SearchField oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.focusNode != widget.focusNode) {
      _detachFocusNode();
      _attachFocusNode(widget.focusNode);
    }
  }

  @override
  void dispose() {
    _detachFocusNode();
    super.dispose();
  }

  void _attachFocusNode(FocusNode? node) {
    _focusNode = node ?? FocusNode();
    _ownsFocusNode = node == null;
    _focusNode.addListener(_handleFocusChanged);
  }

  void _detachFocusNode() {
    _focusNode.removeListener(_handleFocusChanged);
    if (_ownsFocusNode) {
      _focusNode.dispose();
    }
  }

  void _handleFocusChanged() {
    if (mounted) {
      setState(() => _focused = _focusNode.hasFocus);
    }
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    // 单层输入框：外框负责圆角、填充和焦点环，内层 TextField 必须显式关闭
    // 全部边框。只依赖 InputDecoration.collapsed 不够，主题里的
    // enabledBorder / focusedBorder 会被 applyDefaults 合并回来，形成两层框。
    final borderColor = _focused
        ? colors.accent
        : _hovered
        ? colors.strong
        : Colors.transparent;

    return MouseRegion(
      onEnter: (_) => setState(() => _hovered = true),
      onExit: (_) => setState(() => _hovered = false),
      child: SizedBox(
        key: const ValueKey<String>('site-search'),
        width: widget.width,
        child: AnimatedContainer(
          duration: AtsumeDurations.fast,
          height: 38,
          padding: const EdgeInsets.symmetric(horizontal: 14),
          decoration: BoxDecoration(
            color: colors.ground,
            borderRadius: AtsumeRadii.pill,
            border: Border.all(color: borderColor),
          ),
          child: Row(
            children: <Widget>[
              Icon(
                Icons.search,
                size: 16,
                color: _focused ? colors.accent : colors.muted,
              ),
              const SizedBox(width: 8),
              Expanded(
                child: TextField(
                  controller: widget.controller,
                  focusNode: _focusNode,
                  onSubmitted: widget.onSearch,
                  textInputAction: TextInputAction.search,
                  style: textTheme.bodyMedium?.copyWith(fontSize: 13),
                  cursorColor: colors.accent,
                  decoration: InputDecoration(
                    hintText: widget.hint,
                    hintStyle: textTheme.bodySmall?.copyWith(
                      fontSize: 12.5,
                      color: colors.muted.withValues(alpha: 0.8),
                    ),
                    border: InputBorder.none,
                    enabledBorder: InputBorder.none,
                    focusedBorder: InputBorder.none,
                    disabledBorder: InputBorder.none,
                    errorBorder: InputBorder.none,
                    focusedErrorBorder: InputBorder.none,
                    isCollapsed: true,
                    contentPadding: EdgeInsets.zero,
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
