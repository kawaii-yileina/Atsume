import 'dart:async';
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';
import 'package:flutter/widgets.dart';

import '../backend/local_api_auth.dart';
import 'disk_image_cache.dart';

/// 图片字节下载函数；测试可注入假实现，避免真的联网。
typedef ImageBytesDownloader = Future<Uint8List?> Function(Uri uri);

/// 带磁盘缓存的网络图片 Provider。
///
/// 读取顺序：本地文件 → 联网下载并写回本地 → 交给 Flutter 解码。
/// 失败时抛异常，由 `Image.errorBuilder` 显示占位内容，不会静默显示错图。
@immutable
class AtsumeImageProvider extends ImageProvider<AtsumeImageProvider> {
  const AtsumeImageProvider(
    this.url, {
    this.cache,
    this.downloader,
    this.scale = 1.0,
  });

  final String url;

  final DiskImageCache? cache;

  final ImageBytesDownloader? downloader;

  final double scale;

  DiskImageCache get _cache => cache ?? appDiskImageCache;

  @override
  Future<AtsumeImageProvider> obtainKey(ImageConfiguration configuration) =>
      SynchronousFuture<AtsumeImageProvider>(this);

  @override
  ImageStreamCompleter loadImage(
    AtsumeImageProvider key,
    ImageDecoderCallback decode,
  ) {
    return MultiFrameImageStreamCompleter(
      codec: _loadAsync(key, decode),
      scale: key.scale,
      debugLabel: 'AtsumeImage(${key.url})',
      informationCollector: () => <DiagnosticsNode>[
        DiagnosticsProperty<String>('图片地址', key.url),
      ],
    );
  }

  Future<ui.Codec> _loadAsync(
    AtsumeImageProvider key,
    ImageDecoderCallback decode,
  ) async {
    final bytes = await _readOrDownload(key);
    if (bytes == null || bytes.isEmpty) {
      throw StateError('图片获取失败：${key.url}');
    }
    return decode(await ui.ImmutableBuffer.fromUint8List(bytes));
  }

  Future<Uint8List?> _readOrDownload(AtsumeImageProvider key) async {
    final cache = key._cache;
    final cached = await cache.read(key.url);
    if (cached != null) {
      return cached;
    }
    final downloader = key.downloader ?? _download;
    final Uint8List? downloaded;
    try {
      downloaded = await downloader(Uri.parse(key.url));
    } on Object {
      // 下载失败时保持原样报错，交给 errorBuilder；缓存层不写半截数据。
      return null;
    }
    if (downloaded == null || downloaded.isEmpty) {
      return null;
    }
    await cache.write(key.url, downloaded);
    return downloaded;
  }

  /// 默认下载实现：走 Dart 的 `HttpClient`，因此自动继承系统代理设置。
  static Future<Uint8List?> _download(Uri uri) async {
    final client = HttpClient()..connectionTimeout = const Duration(seconds: 8);
    try {
      final request = await client.getUrl(uri);
      request.headers.set(
        HttpHeaders.acceptHeader,
        'image/avif,image/webp,image/apng,image/*,*/*;q=0.8',
      );
      // 图片代理属于本地接口，需要带本次启动的令牌；外网图片不受影响。
      LocalApiAuth.headersForUri(uri).forEach((name, value) {
        request.headers.set(name, value);
      });
      final response = await request.close();
      if (response.statusCode != HttpStatus.ok) {
        await response.drain<void>();
        return null;
      }
      return await consolidateHttpClientResponseBytes(response);
    } finally {
      client.close(force: true);
    }
  }

  @override
  bool operator ==(Object other) =>
      other is AtsumeImageProvider && other.url == url && other.scale == scale;

  @override
  int get hashCode => Object.hash(url, scale);

  @override
  String toString() => 'AtsumeImageProvider("$url")';
}

/// 统一的网络图片组件：优先显示本地缓存，没有时才联网。
///
/// 只接受各页面实际用到的参数，避免把 `Image.network` 的全部能力复制一遍。
class AtsumeImage extends StatelessWidget {
  const AtsumeImage(
    this.url, {
    super.key,
    this.fit = BoxFit.cover,
    this.width,
    this.height,
    this.alignment = Alignment.center,
    this.placeholder,
    this.errorWidget,
    this.cache,
    this.downloader,
  });

  final String url;

  final BoxFit fit;

  final double? width;

  final double? height;

  final AlignmentGeometry alignment;

  /// 加载中显示的占位；为空时保持原始底色。
  final Widget? placeholder;

  /// 加载失败显示的占位。
  final Widget? errorWidget;

  final DiskImageCache? cache;

  final ImageBytesDownloader? downloader;

  @override
  Widget build(BuildContext context) {
    if (url.isEmpty) {
      return errorWidget ?? placeholder ?? const SizedBox.shrink();
    }
    return Image(
      image: AtsumeImageProvider(url, cache: cache, downloader: downloader),
      fit: fit,
      width: width,
      height: height,
      alignment: alignment,
      frameBuilder: (context, child, frame, wasSynchronouslyLoaded) {
        if (frame == null && !wasSynchronouslyLoaded && placeholder != null) {
          return placeholder!;
        }
        return child;
      },
      errorBuilder: (context, error, stackTrace) =>
          errorWidget ?? placeholder ?? const SizedBox.shrink(),
    );
  }
}
