import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/features/gallery/data/gallery_download_service.dart';
import 'package:nexus_desktop/features/gallery/model/gallery_models.dart';

void main() {
  late HttpServer server;
  late Directory workDir;

  setUpAll(() async {
    server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    final png = base64Decode(
      'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+ip1sAAAAASUVORK5CYII=',
    );
    server.listen((request) async {
      final path = request.uri.path;
      if (path == '/missing') {
        request.response.statusCode = HttpStatus.notFound;
        await request.response.close();
        return;
      }
      if (path == '/empty') {
        request.response.headers.contentType = ContentType('image', 'png');
        await request.response.close();
        return;
      }
      if (path == '/html') {
        request.response.headers.contentType = ContentType.html;
        request.response.write('<html><body>需要登录</body></html>');
        await request.response.close();
        return;
      }
      if (path == '/video.mp4') {
        request.response.headers.contentType = ContentType('video', 'mp4');
        request.response.add(<int>[0, 0, 0, 24, 102, 116, 121, 112]);
        await request.response.close();
        return;
      }
      request.response.headers.contentType = ContentType('image', 'png');
      request.response.add(png);
      await request.response.close();
    });
  });

  tearDownAll(() async {
    await server.close(force: true);
  });

  setUp(() async {
    workDir = await Directory('${Directory.current.path}/build/test-downloads')
        .create(recursive: true);
  });

  tearDown(() async {
    if (await workDir.exists()) {
      await workDir.delete(recursive: true);
    }
  });

  test('图片按顺序编号并写入指定目录', () async {
    final port = server.port;
    final detail = GalleryDetail(
      title: '测试 图集/1',
      items: <GalleryMedia>[
        GalleryMedia(
          type: 'image',
          url: 'http://127.0.0.1:$port/1',
          displayUrl: 'http://127.0.0.1:$port/1',
        ),
        GalleryMedia(
          type: 'image',
          url: 'http://127.0.0.1:$port/2',
          displayUrl: 'http://127.0.0.1:$port/2',
        ),
      ],
    );
    final progress = <int>[];

    final folder = await const GalleryDownloadService().downloadImages(
      detail: detail,
      directory: workDir.path,
      onProgress: (done, total) => progress.add(done),
    );

    expect(progress, <int>[0, 1, 2]);
    final files = Directory(folder).listSync().whereType<File>().toList()
      ..sort((a, b) => a.path.compareTo(b.path));
    expect(files.map((file) => file.uri.pathSegments.last), <String>[
      '01.png',
      '02.png',
    ]);
    expect(await files.first.length(), greaterThan(0));
    expect(folder, contains('测试 图集 1'));
  });

  test('标题里的 .. 不能把下载目录带出指定位置', () async {
    final port = server.port;
    final detail = GalleryDetail(
      title: '..',
      items: <GalleryMedia>[
        GalleryMedia(
          type: 'image',
          url: 'http://127.0.0.1:$port/1',
          displayUrl: 'http://127.0.0.1:$port/1',
        ),
      ],
    );

    final folder = await const GalleryDownloadService().downloadImages(
      detail: detail,
      directory: workDir.path,
    );

    expect(folder.toLowerCase(), startsWith(workDir.path.toLowerCase()));
    expect(folder, contains('未命名图集'));
  });

  test('直链 mp4 视频可以下载为视频文件', () async {
    final port = server.port;
    final media = GalleryMedia(
      type: 'video',
      url: 'http://127.0.0.1:$port/video.mp4',
    );

    expect(const GalleryDownloadService().isDirectVideo(media), isTrue);

    final folder = await const GalleryDownloadService().downloadVideo(
      media: media,
      directory: workDir.path,
      title: '直链视频',
      index: 0,
    );

    final file = File('$folder/video-01.mp4');
    expect(await file.exists(), isTrue);
    expect(await file.length(), greaterThan(0));
  });

  test('单张图片下载按序号命名', () async {
    final port = server.port;
    final media = GalleryMedia(type: 'image', url: 'http://127.0.0.1:$port/1');

    final folder = await const GalleryDownloadService().downloadImage(
      media: media,
      directory: workDir.path,
      title: '单图',
      index: 4,
    );

    expect(await File('$folder/05.png').exists(), isTrue);
  });

  test('HTTP 非 200 时报错且不留下半截文件', () async {
    final port = server.port;
    final detail = GalleryDetail(
      title: '失败图集',
      items: <GalleryMedia>[
        GalleryMedia(type: 'image', url: 'http://127.0.0.1:$port/missing'),
      ],
    );

    await expectLater(
      const GalleryDownloadService().downloadImages(
        detail: detail,
        directory: workDir.path,
      ),
      throwsA(
        isA<GalleryDownloadException>().having(
          (error) => error.message,
          'message',
          contains('HTTP 404'),
        ),
      ),
    );
    final files = Directory('${workDir.path}/失败图集')
        .listSync()
        .whereType<File>()
        .toList();
    expect(files, isEmpty);
  });

  test('返回 HTML 登录页时不保存成图片', () async {
    final port = server.port;
    final detail = GalleryDetail(
      title: '登录页图集',
      items: <GalleryMedia>[
        GalleryMedia(type: 'image', url: 'http://127.0.0.1:$port/html'),
      ],
    );

    await expectLater(
      const GalleryDownloadService().downloadImages(
        detail: detail,
        directory: workDir.path,
      ),
      throwsA(
        isA<GalleryDownloadException>().having(
          (error) => error.message,
          'message',
          contains('网页而不是文件'),
        ),
      ),
    );
  });

  test('空响应体不会被保存成空文件', () async {
    final port = server.port;
    final detail = GalleryDetail(
      title: '空文件图集',
      items: <GalleryMedia>[
        GalleryMedia(type: 'image', url: 'http://127.0.0.1:$port/empty'),
      ],
    );

    await expectLater(
      const GalleryDownloadService().downloadImages(
        detail: detail,
        directory: workDir.path,
      ),
      throwsA(
        isA<GalleryDownloadException>().having(
          (error) => error.message,
          'message',
          contains('文件为空'),
        ),
      ),
    );
    final files = Directory('${workDir.path}/空文件图集')
        .listSync()
        .whereType<File>()
        .toList();
    expect(files, isEmpty);
  });

  test('Windows 保留设备名不能作为目录名', () async {
    final port = server.port;
    final detail = GalleryDetail(
      title: 'COM5',
      items: <GalleryMedia>[
        GalleryMedia(type: 'image', url: 'http://127.0.0.1:$port/1'),
      ],
    );

    final folder = await const GalleryDownloadService().downloadImages(
      detail: detail,
      directory: workDir.path,
    );

    expect(folder, endsWith('未命名图集'));
  });

  test('非直链的 iframe 视频不会被伪装成可下载文件', () async {
    final media = GalleryMedia(
      type: 'video',
      url: 'https://example.test/embed/1',
    );

    expect(const GalleryDownloadService().isDirectVideo(media), isFalse);
    expect(
      () => const GalleryDownloadService().downloadVideo(
        media: media,
        directory: workDir.path,
        title: '测试',
        index: 0,
      ),
      throwsA(isA<GalleryDownloadException>()),
    );
  });
}
