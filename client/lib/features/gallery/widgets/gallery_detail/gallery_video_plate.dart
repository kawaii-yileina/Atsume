import 'package:material_ui/material_ui.dart';

import '../../../../design/tokens.dart';
import '../../model/gallery_models.dart';

/// 图集里的视频条目：播放、下载、复制地址。
class GalleryVideoPlate extends StatelessWidget {
  const GalleryVideoPlate({
    super.key,
    required this.media,
    required this.onPlay,
    required this.onCopy,
    required this.onDownload,
  });

  final GalleryMedia media;
  final VoidCallback onPlay;
  final VoidCallback onCopy;
  final VoidCallback onDownload;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final kind = media.videoKind;

    return Container(
      padding: const EdgeInsets.all(18),
      decoration: BoxDecoration(
        borderRadius: AtsumeRadii.lg,
        border: Border.all(color: colors.hairline),
        color: colors.panel,
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.center,
        children: <Widget>[
          InkWell(
            onTap: onPlay,
            borderRadius: AtsumeRadii.md,
            child: Container(
              width: 120,
              height: 76,
              decoration: BoxDecoration(
                color: colors.ink,
                borderRadius: AtsumeRadii.md,
              ),
              alignment: Alignment.center,
              child: Icon(
                Icons.play_arrow_rounded,
                size: 34,
                color: colors.onAccent,
              ),
            ),
          ),
          const SizedBox(width: 18),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text('视频', style: textTheme.titleMedium),
                const SizedBox(height: 5),
                Text(switch (kind) {
                  GalleryVideoKind.file => '这个视频是可下载的文件，也可以直接在应用内播放。',
                  GalleryVideoKind.hls => '这个视频是流式播放地址，可以直接在应用内播放。',
                  GalleryVideoKind.embed => '内嵌播放器会在应用内打开，由源站控制清晰度和播放控件。',
                }, style: textTheme.bodySmall),
                const SizedBox(height: 7),
                Text(
                  media.url,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.labelSmall?.copyWith(
                    fontSize: 10,
                    letterSpacing: 0.2,
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(width: 16),
          Wrap(
            spacing: 6,
            children: <Widget>[
              TextButton.icon(
                onPressed: onPlay,
                icon: const Icon(Icons.play_circle_outline, size: 17),
                label: const Text('播放'),
              ),
              TextButton(onPressed: onDownload, child: const Text('下载')),
              TextButton(onPressed: onCopy, child: const Text('复制地址')),
            ],
          ),
        ],
      ),
    );
  }
}
