import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../../shared/atsume_cover.dart';
import '../model/work_models.dart';

/// 索引结果的一格。
///
/// 浏览型页面里，封面和标题才是信息主体：封面按 2:3 铺满格子宽度，
/// 标题、原名和元信息排在下方，形成三级层次。格子之间只用留白分隔，
/// 不再给每一格画底边，避免变成一排排小卡片。
class CatalogResultRow extends StatelessWidget {
  const CatalogResultRow({
    super.key,
    required this.number,
    required this.item,
    required this.onTap,
  });

  final int number;
  final WorkItem item;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    // 元信息拆成两行，而不是让一整串信息自然折行：
    // 第一行是本作的客观事实，第二行是评分与来源，六列网格里也保持稳定节奏。
    final facts = <String>[
      number.toString().padLeft(3, '0'),
      if (item.year != null) '${item.year}',
      if (item.episodeText.isNotEmpty) item.episodeText,
      if (item.statusText.isNotEmpty) item.statusText,
    ];
    final credits = <String>[
      if (item.sourceScore.isNotEmpty) '评分 ${item.sourceScore}',
      if (item.sourceName.isNotEmpty) item.sourceName,
    ];
    // 没有封面时用作品类型兜底，比一个通用图标更能说明这一格是什么。
    final coverFallback = Container(
      color: colors.panel,
      alignment: Alignment.center,
      child: Text(
        item.type.label,
        style: textTheme.labelSmall?.copyWith(color: colors.muted),
      ),
    );

    return InkWell(
      onTap: onTap,
      hoverColor: colors.accent.withValues(alpha: 0.04),
      borderRadius: AtsumeRadii.md,
      child: Padding(
        padding: const EdgeInsets.all(2),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            AspectRatio(
              aspectRatio: 2 / 3,
              child: ClipRRect(
                borderRadius: AtsumeRadii.md,
                child: DecoratedBox(
                  decoration: BoxDecoration(
                    border: Border.all(color: colors.hairline),
                    borderRadius: AtsumeRadii.md,
                  ),
                  child: AtsumeCover(
                    url: item.coverUrl,
                    placeholder: coverFallback,
                    emptyWidget: coverFallback,
                    errorWidget: coverFallback,
                  ),
                ),
              ),
            ),
            const SizedBox(height: 10),
            // 固定两行标题和一行原名的占位，让同一排的元信息落在同一条基线上；
            // 否则标题长短不一，评分和来源会上下错位，网格显得松散。
            SizedBox(
              height: 42,
              child: Align(
                alignment: Alignment.topLeft,
                child: Text(
                  item.title.isEmpty ? '未命名作品' : item.title,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.titleMedium?.copyWith(
                    fontSize: 15.5,
                    height: 1.35,
                    fontWeight: FontWeight.w500,
                  ),
                ),
              ),
            ),
            const SizedBox(height: 3),
            SizedBox(
              height: 20,
              child:
                  item.originalTitle.isNotEmpty &&
                      item.originalTitle != item.title
                  ? Text(
                      item.originalTitle,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.bodySmall?.copyWith(fontSize: 12.5),
                    )
                  : const SizedBox.shrink(),
            ),
            if (facts.isNotEmpty) ...<Widget>[
              const SizedBox(height: 6),
              Text(
                facts.join(' · '),
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: textTheme.labelMedium?.copyWith(
                  fontSize: 11.5,
                  height: 1.5,
                  letterSpacing: 0.3,
                  color: colors.muted,
                ),
              ),
            ],
            if (credits.isNotEmpty) ...<Widget>[
              const SizedBox(height: 2),
              Text(
                credits.join(' · '),
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: textTheme.labelMedium?.copyWith(
                  fontSize: 11.5,
                  height: 1.5,
                  letterSpacing: 0.3,
                  color: colors.muted,
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }
}
