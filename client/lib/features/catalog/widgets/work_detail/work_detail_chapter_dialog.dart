import 'package:material_ui/material_ui.dart';

import '../../../../core/platform/external_links.dart';
import '../../../../design/tokens.dart';
import '../../model/work_models.dart';

/// 小说 / 漫画目录。
///
/// 当前版本不做站内阅读器，章节点击后交给系统浏览器；
/// 这样既能看到来源站的真实内容，也不会把章节页塞进播放器。
class WorkDetailChapterDialog extends StatelessWidget {
  const WorkDetailChapterDialog({super.key, required this.detail});

  final WorkDetail detail;

  Future<void> _openUrl(BuildContext context, String url) async {
    final opened = await openExternalUrl(url);
    if (!context.mounted || opened) {
      return;
    }
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(content: Text('无法打开链接，请检查网络或稍后重试。'), width: 360),
    );
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final units = detail.units;
    final isComic = detail.summary.type == WorkType.comic;
    final unitName = isComic ? '话' : '章';
    final sourcePage = detail.summary.detailUrl;
    final height = (MediaQuery.sizeOf(context).height * 0.72).clamp(
      360.0,
      640.0,
    );

    return Dialog(
      backgroundColor: colors.panel,
      insetPadding: const EdgeInsets.all(24),
      shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.lg),
      child: SizedBox(
        width: 620,
        height: height,
        child: Column(
          children: <Widget>[
            Padding(
              padding: const EdgeInsets.fromLTRB(24, 20, 14, 14),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        Text('目录', style: textTheme.titleMedium),
                        const SizedBox(height: 4),
                        Text(
                          '共 ${units.length} $unitName · 章节在系统浏览器打开',
                          style: textTheme.bodySmall?.copyWith(
                            color: colors.muted,
                          ),
                        ),
                      ],
                    ),
                  ),
                  IconButton(
                    tooltip: '关闭目录',
                    onPressed: () => Navigator.of(context).pop(),
                    icon: Icon(Icons.close, size: 18, color: colors.muted),
                    style: IconButton.styleFrom(
                      shape: const RoundedRectangleBorder(
                        borderRadius: AtsumeRadii.sm,
                      ),
                    ),
                  ),
                ],
              ),
            ),
            Divider(color: colors.hairline, height: 1),
            Expanded(
              child: units.isEmpty
                  ? Center(
                      child: Padding(
                        padding: const EdgeInsets.all(24),
                        child: Column(
                          mainAxisSize: MainAxisSize.min,
                          children: <Widget>[
                            Text('来源没有返回章节列表。', style: textTheme.bodyMedium),
                            const SizedBox(height: 12),
                            OutlinedButton(
                              onPressed: sourcePage.isEmpty
                                  ? null
                                  : () => _openUrl(context, sourcePage),
                              child: const Text('打开来源页'),
                            ),
                          ],
                        ),
                      ),
                    )
                  : ListView.separated(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 8,
                        vertical: 6,
                      ),
                      itemCount: units.length,
                      separatorBuilder: (context, index) => Divider(
                        color: colors.hairline,
                        height: 1,
                        indent: 52,
                      ),
                      itemBuilder: (context, index) {
                        final unit = units[index];
                        return InkWell(
                          onTap: unit.url.isEmpty
                              ? null
                              : () => _openUrl(context, unit.url),
                          hoverColor: colors.accent.withValues(alpha: 0.04),
                          borderRadius: AtsumeRadii.sm,
                          child: Padding(
                            padding: const EdgeInsets.symmetric(
                              horizontal: 8,
                              vertical: 10,
                            ),
                            child: Row(
                              children: <Widget>[
                                SizedBox(
                                  width: 44,
                                  child: Text(
                                    '${index + 1}',
                                    style: textTheme.labelMedium?.copyWith(
                                      fontSize: 10.5,
                                      color: colors.muted,
                                    ),
                                  ),
                                ),
                                Expanded(
                                  child: Text(
                                    unit.label,
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: textTheme.bodyMedium?.copyWith(
                                      fontSize: 13.5,
                                    ),
                                  ),
                                ),
                                const SizedBox(width: 12),
                                Icon(
                                  Icons.open_in_new,
                                  size: 14,
                                  color: colors.muted,
                                ),
                              ],
                            ),
                          ),
                        );
                      },
                    ),
            ),
            Divider(color: colors.hairline, height: 1),
            Padding(
              padding: const EdgeInsets.fromLTRB(24, 10, 16, 10),
              child: Row(
                children: <Widget>[
                  Expanded(
                    child: Text(
                      '内容来自 ${detail.summary.sourceName}',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.bodySmall?.copyWith(color: colors.muted),
                    ),
                  ),
                  TextButton(
                    onPressed: sourcePage.isEmpty
                        ? null
                        : () => _openUrl(context, sourcePage),
                    child: const Text('打开来源页'),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
