import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../model/content_category.dart';

/// 内容类型筛选：和收藏状态胶囊同一行，选中后立即重新查询。
///
/// 用 [MenuAnchor] 而不是 [PopupMenuButton]，和收藏菜单、索引页筛选的
/// 交互与视觉保持一致。
class MineCategoryMenu extends StatefulWidget {
  const MineCategoryMenu({
    super.key,
    required this.category,
    required this.onSelected,
  });

  final ContentCategory category;
  final ValueChanged<ContentCategory> onSelected;

  @override
  State<MineCategoryMenu> createState() => _CategoryMenuState();
}

class _CategoryMenuState extends State<MineCategoryMenu> {
  final MenuController _menu = MenuController();

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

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
        for (final item in ContentCategory.visible)
          MenuItemButton(
            onPressed: () {
              _menu.close();
              widget.onSelected(item);
            },
            leadingIcon: SizedBox(
              width: 16,
              child: item == widget.category
                  ? Icon(Icons.check, size: 16, color: colors.accent)
                  : null,
            ),
            style: MenuItemButton.styleFrom(
              foregroundColor: item == widget.category
                  ? colors.accent
                  : colors.ink,
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 4),
              minimumSize: const Size(140, 38),
              textStyle: textTheme.bodyMedium?.copyWith(fontSize: 13),
            ),
            child: Text(item.menuLabel),
          ),
      ],
      child: Tooltip(
        message: '按内容类型筛选',
        child: InkWell(
          onTap: () => _menu.isOpen ? _menu.close() : _menu.open(),
          borderRadius: AtsumeRadii.pill,
          child: Container(
            height: 32,
            padding: const EdgeInsets.symmetric(horizontal: 14),
            decoration: BoxDecoration(
              color: colors.panel,
              border: Border.all(color: colors.hairline),
              borderRadius: AtsumeRadii.pill,
            ),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                Text(
                  widget.category.menuLabel,
                  style: textTheme.bodySmall?.copyWith(
                    fontSize: 12.5,
                    color: colors.ink,
                  ),
                ),
                const SizedBox(width: 6),
                Icon(Icons.expand_more, size: 16, color: colors.muted),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
