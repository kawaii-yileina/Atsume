import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../data/favorite_repository.dart';
import '../model/favorite_status.dart';

/// 收藏按钮 + 状态菜单。
///
/// 点击按钮直接展开「想看 / 在看 / 看过」，点空白处自动收起；
/// 不用弹窗，避免打断用户正在做的事。已收藏时菜单底部多一项「取消收藏」。
class FavoriteMenuButton extends ConsumerStatefulWidget {
  const FavoriteMenuButton({
    super.key,
    required this.contentType,
    required this.contentKey,
    required this.source,
    required this.title,
    this.coverUrl = '',
    this.detailUrl = '',
    this.tags = const <String>[],
    this.favorited,
    this.status,
    this.compact = false,
    this.onChanged,
  });

  final String contentType;
  final String contentKey;
  final String source;
  final String title;
  final String coverUrl;
  final String detailUrl;
  final List<String> tags;

  /// 列表页只有布尔值；为 null 时表示未知，首次点开菜单会补查状态。
  final bool? favorited;

  /// 已知状态时直接传入，省一次请求。
  final FavoriteStatus? status;

  /// 图库卡片上的圆形小按钮。
  final bool compact;

  /// 状态变化回调：null 表示取消收藏。
  final ValueChanged<FavoriteStatus?>? onChanged;

  @override
  ConsumerState<FavoriteMenuButton> createState() => _FavoriteMenuButtonState();
}

class _FavoriteMenuButtonState extends ConsumerState<FavoriteMenuButton> {
  final MenuController _menu = MenuController();
  FavoriteStatus? _status;
  bool _favorited = false;
  bool _known = false;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    _status = widget.status;
    _favorited = widget.favorited ?? widget.status != null;
    // 明确未收藏时不必再查；明确已收藏但不知道具体分类时，等第一次点开再查。
    _known = widget.status != null || widget.favorited == false;
  }

  @override
  void didUpdateWidget(FavoriteMenuButton oldWidget) {
    super.didUpdateWidget(oldWidget);
    // 列表页重新回填收藏状态后，按钮内部状态要跟着变，否则图标会停在旧值。
    if (widget.favorited != null && widget.favorited != oldWidget.favorited) {
      _favorited = widget.favorited!;
      _known = widget.status != null || widget.favorited == false;
    }
    if (widget.status != null) {
      _status = widget.status;
      _known = true;
    }
  }

  Future<void> _ensureStatus() async {
    if (_known || _busy) {
      return;
    }
    try {
      final record = await ref
          .read(favoriteRepositoryProvider)
          .find(contentType: widget.contentType, contentKey: widget.contentKey);
      if (mounted) {
        setState(() {
          _status = record?.status;
          _favorited = record != null;
          _known = true;
        });
      }
    } catch (_) {
      // 查询失败仍然展示菜单，用户可以从头选择状态。
      if (mounted) {
        setState(() => _known = true);
      }
    }
  }

  Future<void> _toggleMenu() async {
    if (_busy) {
      return;
    }
    if (_menu.isOpen) {
      _menu.close();
      return;
    }
    await _ensureStatus();
    if (!mounted) {
      return;
    }
    _menu.open();
  }

  Future<void> _apply(FavoriteStatus status) async {
    if (_busy) {
      return;
    }
    setState(() => _busy = true);
    try {
      await ref
          .read(favoriteRepositoryProvider)
          .collect(
            contentType: widget.contentType,
            source: widget.source,
            contentKey: widget.contentKey,
            title: widget.title,
            status: status,
            coverUrl: widget.coverUrl,
            detailUrl: widget.detailUrl,
            tags: widget.tags,
          );
      if (!mounted) {
        return;
      }
      setState(() {
        _status = status;
        _favorited = true;
        _known = true;
      });
      widget.onChanged?.call(status);
      _showMessage('已加入「${status.label}」');
    } catch (error) {
      _showMessage('收藏失败：$error');
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  Future<void> _clear() async {
    if (_busy) {
      return;
    }
    setState(() => _busy = true);
    try {
      await ref
          .read(favoriteRepositoryProvider)
          .remove(
            contentType: widget.contentType,
            contentKey: widget.contentKey,
          );
      if (!mounted) {
        return;
      }
      setState(() {
        _status = null;
        _favorited = false;
        _known = true;
      });
      widget.onChanged?.call(null);
      _showMessage('已取消收藏');
    } catch (error) {
      _showMessage('取消收藏失败：$error');
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  void _showMessage(String message) {
    if (!mounted) {
      return;
    }
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(message), width: 300, backgroundColor: colors.ink),
    );
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final collected = _favorited;

    return MenuAnchor(
      controller: _menu,
      alignmentOffset: const Offset(0, 6),
      style: MenuStyle(
        backgroundColor: WidgetStatePropertyAll<Color>(colors.panel),
        elevation: const WidgetStatePropertyAll<double>(6),
        padding: const WidgetStatePropertyAll<EdgeInsets>(
          EdgeInsets.symmetric(vertical: 6),
        ),
        shape: const WidgetStatePropertyAll<OutlinedBorder>(
          RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
        ),
        side: WidgetStatePropertyAll<BorderSide>(
          BorderSide(color: colors.hairline),
        ),
      ),
      menuChildren: <Widget>[
        for (final status in FavoriteStatus.values)
          MenuItemButton(
            onPressed: () => unawaited(_apply(status)),
            leadingIcon: Icon(
              _status == status ? Icons.check : Icons.bookmark_border,
              size: 16,
              color: _status == status ? colors.accent : colors.muted,
            ),
            style: MenuItemButton.styleFrom(
              foregroundColor: colors.ink,
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 4),
              minimumSize: const Size(150, 38),
              textStyle: textTheme.bodyMedium?.copyWith(fontSize: 13),
            ),
            child: Text(status.label),
          ),
        if (collected) ...<Widget>[
          Divider(color: colors.hairline, height: 9),
          MenuItemButton(
            onPressed: () => unawaited(_clear()),
            leadingIcon: Icon(
              Icons.bookmark_remove_outlined,
              size: 16,
              color: colors.muted,
            ),
            style: MenuItemButton.styleFrom(
              foregroundColor: colors.muted,
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 4),
              minimumSize: const Size(150, 38),
              textStyle: textTheme.bodyMedium?.copyWith(fontSize: 13),
            ),
            child: const Text('取消收藏'),
          ),
        ],
      ],
      child: Tooltip(
        message: collected ? '收藏：${_status?.label ?? '已收藏'}' : '收藏',
        child: widget.compact
            ? _CompactTrigger(
                collected: collected,
                busy: _busy,
                onTap: _toggleMenu,
              )
            : _WideTrigger(
                collected: collected,
                busy: _busy,
                label: collected ? (_status?.label ?? '已收藏') : '收藏',
                onTap: _toggleMenu,
              ),
      ),
    );
  }
}

class _CompactTrigger extends StatelessWidget {
  const _CompactTrigger({
    required this.collected,
    required this.busy,
    required this.onTap,
  });

  final bool collected;
  final bool busy;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;

    return InkResponse(
      onTap: busy ? null : onTap,
      radius: 20,
      containedInkWell: true,
      highlightShape: BoxShape.circle,
      child: Container(
        width: 34,
        height: 34,
        decoration: BoxDecoration(
          color: colors.panel.withValues(alpha: 0.92),
          shape: BoxShape.circle,
        ),
        alignment: Alignment.center,
        child: Icon(
          collected ? Icons.bookmark : Icons.bookmark_border,
          size: 17,
          color: collected ? colors.accent : colors.ink,
        ),
      ),
    );
  }
}

class _WideTrigger extends StatelessWidget {
  const _WideTrigger({
    required this.collected,
    required this.busy,
    required this.label,
    required this.onTap,
  });

  final bool collected;
  final bool busy;
  final String label;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return InkWell(
      onTap: busy ? null : onTap,
      borderRadius: AtsumeRadii.md,
      child: Container(
        height: 34,
        padding: const EdgeInsets.symmetric(horizontal: 12),
        decoration: BoxDecoration(
          color: collected ? colors.accent.withValues(alpha: 0.10) : null,
          border: Border.all(
            color: collected ? colors.accent : colors.hairline,
          ),
          borderRadius: AtsumeRadii.md,
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            Icon(
              collected ? Icons.bookmark : Icons.bookmark_border,
              size: 16,
              color: collected ? colors.accent : colors.ink,
            ),
            const SizedBox(width: 6),
            Text(
              label,
              style: textTheme.bodySmall?.copyWith(
                fontSize: 12.5,
                color: collected ? colors.accent : colors.ink,
              ),
            ),
          ],
        ),
      ),
    );
  }
}
