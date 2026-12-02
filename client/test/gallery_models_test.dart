import 'package:flutter_test/flutter_test.dart';
import 'package:atsume/core/backend/local_api_client.dart';
import 'package:atsume/features/gallery/model/gallery_models.dart';

void main() {
  test('GalleryItem JSON 映射完整，缺省字段不会抛异常', () {
    final entry = GalleryEntry.fromJson(<String, dynamic>{
      'kind': 'gallery',
      'title': '示例图集',
      'url': 'https://example.test/g/1',
      'galleryUrl': 'https://example.test/g/1',
      'thumbUrl': 'https://img.test/1.jpg',
      'tags': <dynamic>['cosplay', ''],
      'author': '作者',
      'sourceName': '测试图库',
      'displayUrl': '/api/image/proxy?src=x',
    });

    expect(entry.isGallery, isTrue);
    expect(entry.tags, <String>['cosplay']);
    expect(entry.targetUrl, 'https://example.test/g/1');
    expect(entry.previewUrl, '/api/image/proxy?src=x');
  });

  test('相对 displayUrl 会被补成本地绝对地址', () {
    final client = LocalApiClient(port: 17890);

    expect(
      client.absoluteUrl('/api/image/proxy?src=https%3A%2F%2Fimg.test%2F1.jpg'),
      'http://127.0.0.1:17890/api/image/proxy?src=https%3A%2F%2Fimg.test%2F1.jpg',
    );
    expect(
      client.absoluteUrl('https://img.test/1.jpg'),
      'https://img.test/1.jpg',
    );
    expect(client.absoluteUrl(''), '');
  });

  test('详情保留图片与视频的原始顺序，并解析相对图片地址', () {
    final detail = GalleryDetail.fromJson(<String, dynamic>{
      'title': '示例图集',
      'items': <dynamic>[
        <String, dynamic>{
          'type': 'video',
          'url': 'https://example.test/video/1',
        },
        <String, dynamic>{
          'type': 'image',
          'url': 'https://img.test/1.jpg',
          'displayUrl': '/api/image/proxy?src=1',
        },
        <String, dynamic>{'type': 'image', 'url': 'https://img.test/2.jpg'},
      ],
    }, resolveUrl: LocalApiClient(port: 17890).absoluteUrl);

    expect(detail.items.map((item) => item.type), <String>[
      'video',
      'image',
      'image',
    ]);
    expect(detail.images, hasLength(2));
    expect(detail.videos, hasLength(1));
    expect(
      detail.items[1].imageUrl,
      'http://127.0.0.1:17890/api/image/proxy?src=1',
    );
    expect(detail.items[2].imageUrl, 'https://img.test/2.jpg');
  });

  test('视频地址按扩展名区分文件、HLS 和播放页', () {
    const mp4 = GalleryMedia(
      type: 'video',
      url: 'https://cdn.test/a.MP4?token=1',
    );
    const hls = GalleryMedia(
      type: 'video',
      url: 'https://cdn.test/a/index.m3u8',
    );
    const embed = GalleryMedia(
      type: 'video',
      url: 'https://example.test/player/1',
    );

    expect(mp4.videoKind, GalleryVideoKind.file);
    expect(mp4.isDirectVideo, isTrue);
    expect(mp4.isDownloadableVideo, isTrue);
    expect(hls.videoKind, GalleryVideoKind.hls);
    expect(hls.isDirectVideo, isTrue);
    expect(hls.isDownloadableVideo, isFalse);
    expect(embed.videoKind, GalleryVideoKind.embed);
    expect(embed.isDirectVideo, isFalse);
    expect(embed.isDownloadableVideo, isFalse);
  });

  test('图片条目不会被误判成可播放视频', () {
    const image = GalleryMedia(type: 'image', url: 'https://img.test/1.mp4');

    expect(image.videoKind, GalleryVideoKind.embed);
    expect(image.isDirectVideo, isFalse);
  });
}
