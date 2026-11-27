import 'package:material_ui/material_ui.dart';

import '../../../../design/tokens.dart';

/// 图集详情顶栏：返回图库、标题、来源、收藏与下载全部。
class GalleryDetailTopBar extends StatelessWidget {
  const GalleryDetailTopBar({
    super.key,
    required this.title,
    required this.sourceName,
    required this.favoriteButton,
    required this.onDownload,
    required this.onBack,
  });

  final String title;
  final String sourceName;
  final Widget favoriteButton;
  final VoidCallback? onDownload;
  final VoidCallback onBack;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      height: 66,
      padding: const EdgeInsets.symmetric(horizontal: 40),
      decoration: BoxDecoration(
        color: colors.panel,
        border: Border(bottom: BorderSide(color: colors.strong)),
      ),
      child: Row(
        children: <Widget>[
          IconButton(
            onPressed: onBack,
            tooltip: '返回图库',
            icon: Icon(Icons.arrow_back, size: 20, color: colors.ink),
            padding: EdgeInsets.zero,
            constraints: const BoxConstraints.tightFor(width: 34, height: 34),
          ),
          const SizedBox(width: 12),
          Text('图库', style: textTheme.labelLarge?.copyWith(fontSize: 12.5)),
          const SizedBox(width: 10),
          Text('/', style: textTheme.labelSmall),
          const SizedBox(width: 10),
          Expanded(
            child: Text(
              title.isEmpty ? '图集' : title,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: textTheme.bodyMedium?.copyWith(fontSize: 13),
            ),
          ),
          if (sourceName.isNotEmpty) ...<Widget>[
            const SizedBox(width: 16),
            Text(
              sourceName,
              style: textTheme.labelSmall?.copyWith(
                fontSize: 9.5,
                color: colors.muted,
              ),
            ),
          ],
          const SizedBox(width: 14),
          favoriteButton,
          const SizedBox(width: 4),
          IconButton(
            onPressed: onDownload,
            tooltip: '下载全部图片',
            icon: Icon(Icons.download_outlined, size: 19, color: colors.muted),
            style: IconButton.styleFrom(
              shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
            ),
          ),
        ],
      ),
    );
  }
}
