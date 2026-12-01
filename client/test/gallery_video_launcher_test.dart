import 'package:atsume/features/gallery/gallery_file_video_page.dart';
import 'package:atsume/features/gallery/gallery_video_launcher.dart';
import 'package:atsume/features/gallery/gallery_video_page.dart';
import 'package:atsume/features/gallery/model/gallery_models.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('直链文件和 HLS 使用文件播放页', () {
    const mp4 = GalleryMedia(type: 'video', url: 'https://cdn.test/a.mp4');
    const hls = GalleryMedia(type: 'video', url: 'https://cdn.test/a.m3u8');

    expect(
      buildGalleryVideoPage(media: mp4, title: '示例'),
      isA<GalleryFileVideoPage>(),
    );
    expect(
      buildGalleryVideoPage(media: hls, title: '示例'),
      isA<GalleryFileVideoPage>(),
    );
  });

  test('第三方播放页仍使用 WebView2', () {
    const embed = GalleryMedia(
      type: 'video',
      url: 'https://example.test/player/1',
    );

    expect(
      buildGalleryVideoPage(media: embed, title: '示例'),
      isA<GalleryVideoPage>(),
    );
  });
}
