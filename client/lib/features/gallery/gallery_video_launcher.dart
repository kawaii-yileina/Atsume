import 'package:material_ui/material_ui.dart';

import '../../core/logging/app_logger.dart';
import 'gallery_file_video_page.dart';
import 'gallery_video_page.dart';
import 'model/gallery_models.dart';

/// 按视频条目类型选择播放页。
///
/// 直链文件和 HLS 交给 libmpv；只有第三方播放器页面才用 WebView2。
Widget buildGalleryVideoPage({
  required GalleryMedia media,
  required String title,
  String sourceName = '',
  String referer = '',
}) {
  return switch (media.videoKind) {
    GalleryVideoKind.file || GalleryVideoKind.hls => GalleryFileVideoPage(
      media: media,
      title: title,
      sourceName: sourceName,
      referer: referer,
    ),
    GalleryVideoKind.embed => GalleryVideoPage(
      media: media,
      title: title,
      sourceName: sourceName,
    ),
  };
}

/// 打开图集视频，并在日志里记录实际选择的是文件播放还是内嵌播放。
Future<void> openGalleryVideo(
  BuildContext context, {
  required GalleryMedia media,
  required String title,
  String sourceName = '',
  String referer = '',
}) async {
  if (media.url.isEmpty) {
    AppLogger.instance.warn('视频条目没有可用地址，已跳过：title=$title');
    return;
  }
  final kind = media.videoKind;
  AppLogger.instance.info('打开图集视频：type=${kind.name}，url=${media.url}');
  await Navigator.of(context).push<void>(
    MaterialPageRoute<void>(
      builder: (context) => buildGalleryVideoPage(
        media: media,
        title: title,
        sourceName: sourceName,
        referer: referer,
      ),
    ),
  );
}
