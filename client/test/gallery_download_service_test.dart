import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:atsume/features/gallery/data/gallery_download_service.dart';
import 'package:atsume/features/gallery/model/gallery_models.dart';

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
      if (path == '/bad.exe') {
        // 远端用可执行扩展名伪装图片，客户端必须按白名单落盘。
        request.response.headers.contentType = ContentType.binary;
        request.response.add(png);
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

  GalleryDetail detailWith(String title, List<String> urls, {String sourceUrl = ''}) {
    return GalleryDetail(
      title: title,
      sourceUrl: sourceUrl,
      items: urls
          .map((url) => GalleryMedia(type: 'image', url: url, displayUrl: url))
          .toList(),
    );
  }

  test('图片按顺序编号并写入指定目录', () async {
    final port = server.port;
    final detail = detailWith('测试 图集/1', <String>[
      'http://127.0.0.1:$port/1',
      'http://127.0.0.1:$port/2',
    ]);
    final progress = <int>[];

    final result = await const GalleryDownloadService().downloadImages(
      detail: detail,
      directory: workDir.path,
      onProgress: (done, total) => progress.add(done),
    );

    expect(progress, <int>[0, 1, 2]);
    expect(result.saved, 2);
    expect(result.failed, isEmpty);
    expect(result.cancelled, isFalse);
    final files = Directory(result.folderPath)
        .listSync()
        .whereType<File>()
        .toList()
      ..sort((a, b) => a.path.compareTo(b.path));
    expect(files.map((file) => file.uri.pathSegments.last), <String>[
      '01.png',
      '02.png',
    ]);
    expect(await files.first.length(), greaterThan(0));
    expect(result.folderPath, contains('测试 图集 1'));
  });

  test('标题里的 .. 不能把下载目录带出指定位置', () async {
    final port = server.port;
    final detail = detailWith('..', <String>['http://127.0.0.1:$port/1']);

    final result = await const GalleryDownloadService().downloadImages(
      detail: detail,
      directory: workDir.path,
    );

    expect(
      result.folderPath.toLowerCase(),
      startsWith(workDir.path.toLowerCase()),
    );
    expect(result.folderPath, contains('未命名图集'));
  });

  test('同名图集来自不同来源时不会互相覆盖', () async {
    final port = server.port;
    final first = detailWith(
      '同名图集',
      <String>['http://127.0.0.1:$port/1'],
      sourceUrl: 'https://a.example/gallery/1',
    );
    final second = detailWith(
      '同名图集',
      <String>['http://127.0.0.1:$port/2'],
      sourceUrl: 'https://b.example/gallery/2',
    );

    final service = const GalleryDownloadService();
    final firstResult = await service.downloadImages(
      detail: first,
      directory: workDir.path,
    );
    final secondResult = await service.downloadImages(
      detail: second,
      directory: workDir.path,
    );

    expect(firstResult.folderPath, isNot(secondResult.folderPath));
    expect(Directory(firstResult.folderPath).existsSync(), isTrue);
    expect(Directory(secondResult.folderPath).existsSync(), isTrue);
  });

  test('直链 mp4 视频可以下载为视频文件', () async {
    final port = server.port;
    final media = GalleryMedia(
      type: 'video',
      url: 'http://127.0.0.1:$port/video.mp4',
    );

    expect(const GalleryDownloadService().isDownloadableVideo(media), isTrue);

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

  test('HTTP 非 200 的单张失败被记录，且不留下半截文件', () async {
    final port = server.port;
    final detail = detailWith('失败图集', <String>[
      'http://127.0.0.1:$port/missing',
      'http://127.0.0.1:$port/1',
    ]);

    final result = await const GalleryDownloadService().downloadImages(
      detail: detail,
      directory: workDir.path,
    );

    // 第一张失败不中止整组，第二张仍然会下载。
    expect(result.saved, 1);
    expect(result.failed, hasLength(1));
    expect(result.failed.first, contains('HTTP 404'));
    final files = Directory(result.folderPath)
        .listSync()
        .whereType<File>()
        .toList();
    expect(files, hasLength(1));
    expect(files.single.uri.pathSegments.last, '02.png');
  });

  test('返回 HTML 登录页时记录失败，不保存成图片', () async {
    final port = server.port;
    final detail = detailWith('登录页图集', <String>[
      'http://127.0.0.1:$port/html',
    ]);

    final result = await const GalleryDownloadService().downloadImages(
      detail: detail,
      directory: workDir.path,
    );

    expect(result.saved, 0);
    expect(result.failed.single, contains('网页而不是文件'));
    expect(
      Directory(result.folderPath).listSync().whereType<File>(),
      isEmpty,
    );
  });

  test('空响应体不会被保存成空文件', () async {
    final port = server.port;
    final detail = detailWith('空文件图集', <String>[
      'http://127.0.0.1:$port/empty',
    ]);

    final result = await const GalleryDownloadService().downloadImages(
      detail: detail,
      directory: workDir.path,
    );

    expect(result.saved, 0);
    expect(result.failed.single, contains('文件为空'));
    expect(
      Directory(result.folderPath).listSync().whereType<File>(),
      isEmpty,
    );
  });

  test('取消后停止后续下载并保留已保存的图片', () async {
    final port = server.port;
    final detail = detailWith('可取消图集', <String>[
      'http://127.0.0.1:$port/1',
      'http://127.0.0.1:$port/2',
      'http://127.0.0.1:$port/3',
    ]);
    var savedSoFar = 0;

    final result = await const GalleryDownloadService().downloadImages(
      detail: detail,
      directory: workDir.path,
      onProgress: (done, total) => savedSoFar = done,
      shouldCancel: () => savedSoFar >= 1,
    );

    expect(result.cancelled, isTrue);
    expect(result.saved, 1);
    expect(result.failed, isEmpty);
    expect(
      Directory(result.folderPath).listSync().whereType<File>(),
      hasLength(1),
    );
  });

  test('Windows 保留设备名不能作为目录名', () async {
    final port = server.port;
    final detail = detailWith('COM5', <String>['http://127.0.0.1:$port/1']);

    final result = await const GalleryDownloadService().downloadImages(
      detail: detail,
      directory: workDir.path,
    );

    expect(result.folderPath, contains('未命名图集'));
  });

  test('非直链的 iframe 视频不会被伪装成可下载文件', () async {
    final media = GalleryMedia(
      type: 'video',
      url: 'https://example.test/embed/1',
    );

    expect(const GalleryDownloadService().isDownloadableVideo(media), isFalse);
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

  test('远端可执行扩展名不会被当作图片保存', () async {
    final port = server.port;
    final detail = detailWith('伪装图集', <String>[
      'http://127.0.0.1:$port/bad.exe',
    ]);

    final result = await const GalleryDownloadService().downloadImages(
      detail: detail,
      directory: workDir.path,
    );

    expect(result.saved, 1);
    final files = Directory(result.folderPath)
        .listSync()
        .whereType<File>()
        .map((file) => file.path)
        .toList();
    expect(files, hasLength(1));
    expect(files.single, endsWith('01.jpg'));
  });

  test('带扩展名的 Windows 设备名也不会作为目录名', () async {
    final port = server.port;
    final detail = detailWith('CON.txt', <String>['http://127.0.0.1:$port/1']);

    final result = await const GalleryDownloadService().downloadImages(
      detail: detail,
      directory: workDir.path,
    );

    expect(result.folderPath, isNot(contains('CON.txt')));
  });
}
