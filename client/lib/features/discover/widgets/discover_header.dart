import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../model/discover_models.dart';

/// 发现页顶部：页面标题、刷新、内容类型切换和一句范围说明。
class DiscoverHeader extends StatelessWidget {
  const DiscoverHeader({
    super.key,
    required this.contentType,
    required this.onSelectContentType,
    required this.refreshing,
    required this.onRefresh,
  });

  final DiscoverContentType contentType;
  final ValueChanged<DiscoverContentType> onSelectContentType;
  final bool refreshing;
  final VoidCallback onRefresh;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          crossAxisAlignment: CrossAxisAlignment.end,
          children: <Widget>[
            Expanded(
              child: Text(
                '发现',
                style: textTheme.displaySmall?.copyWith(
                  fontSize: 20,
                  height: 1.3,
                ),
              ),
            ),
            TextButton.icon(
              onPressed: refreshing ? null : onRefresh,
              icon: refreshing
                  ? const SizedBox(
                      width: 13,
                      height: 13,
                      child: CircularProgressIndicator(strokeWidth: 1.6),
                    )
                  : const Icon(Icons.refresh, size: 16),
              label: Text(refreshing ? '更新中' : '刷新'),
              style: TextButton.styleFrom(
                foregroundColor: colors.accent,
                padding: const EdgeInsets.symmetric(
                  horizontal: 10,
                  vertical: 8,
                ),
              ),
            ),
          ],
        ),
        const SizedBox(height: 8),
        _ContentTypeTabs(
          contentType: contentType,
          onSelect: onSelectContentType,
        ),
        const SizedBox(height: 8),
        Text(
          contentType == DiscoverContentType.anime
              ? '番剧 · 放送表、当季热门与往季番剧'
              : '影视 · 最近上架的电影与剧集',
          style: textTheme.labelSmall?.copyWith(
            fontSize: 11.5,
            color: colors.muted,
          ),
        ),
      ],
    );
  }
}

/// 一级内容类型切换：番剧 / 影视。
///
/// 用低透明度强调色胶囊表示选中，和页签保持同一套语义；
/// 不做巨大标题或图标，免得和下方的放送表/分类抢注意力。
class _ContentTypeTabs extends StatelessWidget {
  const _ContentTypeTabs({required this.contentType, required this.onSelect});

  final DiscoverContentType contentType;
  final ValueChanged<DiscoverContentType> onSelect;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      padding: const EdgeInsets.all(3),
      decoration: BoxDecoration(
        color: colors.ground,
        borderRadius: AtsumeRadii.pill,
        border: Border.all(color: colors.hairline),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          for (final type in DiscoverContentType.values)
            InkWell(
              key: ValueKey<String>('content-type-${type.name}'),
              onTap: () => onSelect(type),
              borderRadius: AtsumeRadii.pill,
              child: AnimatedContainer(
                duration: const Duration(milliseconds: 120),
                curve: Curves.easeOut,
                padding: const EdgeInsets.symmetric(
                  horizontal: 18,
                  vertical: 7,
                ),
                decoration: BoxDecoration(
                  color: type == contentType
                      ? colors.accent.withValues(alpha: 0.12)
                      : Colors.transparent,
                  borderRadius: AtsumeRadii.pill,
                ),
                child: Text(
                  type.label,
                  style: textTheme.labelMedium?.copyWith(
                    fontSize: 13,
                    fontWeight: type == contentType
                        ? FontWeight.w600
                        : FontWeight.w400,
                    color: type == contentType ? colors.accent : colors.muted,
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}
