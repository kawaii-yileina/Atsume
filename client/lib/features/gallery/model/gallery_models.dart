import '../../catalog/model/work_models.dart' show SearchSourceHealth;

/// 图库支持的内容类型。
///
/// `album` 是整组图集（Cosplay、Telegraph 等），`illustration` 是单张插画
/// （Pixiv、Yande.re 等）。两者结果形态相同，只是来源与浏览方式不同。
enum GalleryType {
  album('album', '图集'),
  illustration('illustration', '插画');

  const GalleryType(this.value, this.label);

  final String value;
  final String label;
}

/// 图库结果条目，对应后端 `GalleryItem`。
class GalleryEntry {
  const GalleryEntry({
    required this.kind,
    required this.title,
    required this.url,
    this.thumbUrl = '',
    this.galleryUrl = '',
    this.tags = const <String>[],
    this.author = '',
    this.publishedAt = '',
    this.sourceName = '',
    this.sourceUrl = '',
    this.displayUrl = '',
  });

  /// `gallery` 表示点开后是整组图，`image` 表示单张图。
  final String kind;
  final String title;
  final String url;
  final String thumbUrl;
  final String galleryUrl;
  final List<String> tags;
  final String author;
  final String publishedAt;
  final String sourceName;
  final String sourceUrl;

  /// 后端代理后的缩略图地址；为空时直接用 [thumbUrl]。
  final String displayUrl;

  bool get isGallery => kind == 'gallery';

  /// 后端收藏模型使用 album / illustration 两种内容类型。
  String get favoriteContentType => isGallery ? 'album' : 'illustration';

  /// 收藏唯一键：优先原帖地址，与后端 `FavoriteKeyUtils` 的取法一致。
  String get favoriteContentKey {
    if (sourceUrl.isNotEmpty) {
      return sourceUrl;
    }
    if (url.isNotEmpty) {
      return url;
    }
    return galleryUrl;
  }

  String get favoriteCompositeKey => '$favoriteContentType:$favoriteContentKey';

  /// 打开详情或查看原图时使用的地址。
  String get targetUrl {
    if (isGallery) {
      return galleryUrl.isNotEmpty ? galleryUrl : url;
    }
    return url.isNotEmpty ? url : galleryUrl;
  }

  /// 卡片真正加载的图片地址。
  String get previewUrl {
    if (displayUrl.isNotEmpty) {
      return displayUrl;
    }
    if (thumbUrl.isNotEmpty) {
      return thumbUrl;
    }
    return isGallery ? '' : url;
  }

  GalleryEntry copyWith({String? displayUrl}) {
    return GalleryEntry(
      kind: kind,
      title: title,
      url: url,
      thumbUrl: thumbUrl,
      galleryUrl: galleryUrl,
      tags: tags,
      author: author,
      publishedAt: publishedAt,
      sourceName: sourceName,
      sourceUrl: sourceUrl,
      displayUrl: displayUrl ?? this.displayUrl,
    );
  }

  factory GalleryEntry.fromJson(Map<String, dynamic> json) {
    final tags = (json['tags'] as List<dynamic>? ?? <dynamic>[])
        .map((tag) => tag.toString())
        .where((tag) => tag.isNotEmpty)
        .toList();
    return GalleryEntry(
      kind: (json['kind'] as String? ?? 'image').toLowerCase(),
      title: json['title'] as String? ?? '',
      url: json['url'] as String? ?? '',
      thumbUrl: json['thumbUrl'] as String? ?? '',
      galleryUrl: json['galleryUrl'] as String? ?? '',
      tags: tags,
      author: json['author'] as String? ?? '',
      publishedAt: json['publishedAt'] as String? ?? '',
      sourceName: json['sourceName'] as String? ?? '',
      sourceUrl: json['sourceUrl'] as String? ?? '',
      displayUrl: json['displayUrl'] as String? ?? '',
    );
  }
}

/// 一页图库结果。
class GallerySearchPage {
  const GallerySearchPage({
    required this.items,
    required this.total,
    required this.current,
    required this.pageSize,
    this.favoritedKeys = const <String>{},
    this.sourceWarnings = const <SearchSourceHealth>[],
  });

  final List<GalleryEntry> items;
  final int total;
  final int current;
  final int pageSize;

  /// 后端回填的已收藏复合键（`类型:内容键`）。
  final Set<String> favoritedKeys;

  /// 本次搜索中失败或降级的来源；用于提示结果可能不完整。
  final List<SearchSourceHealth> sourceWarnings;

  bool get hasPrevious => current > 1;

  bool get hasNext {
    if (total > 0) {
      return current * pageSize < total;
    }
    return items.length >= pageSize;
  }
}

/// 视频条目的播放方式。
///
/// 源站可能返回直链文件、HLS 播放清单或第三方播放页；三者需要不同的播放器，
/// 不能都塞进 WebView2：HLS 在 WebView2 里无法播放，直链还可能因缺少 Referer 被拒。
enum GalleryVideoKind {
  /// 可直接交给 libmpv 的媒体文件，例如 mp4 / webm / mkv。
  file,

  /// HLS 播放清单，交给 libmpv 播放，不能按普通文件下载。
  hls,

  /// 第三方播放器页面，只能交给 WebView2 打开。
  embed,
}

/// 图集详情里的一个媒体条目。
class GalleryMedia {
  const GalleryMedia({
    required this.type,
    required this.url,
    this.displayUrl = '',
  });

  /// 可作为普通文件播放和保存的视频扩展名。
  static const Set<String> videoFileExtensions = <String>{
    '.mp4',
    '.webm',
    '.mov',
    '.mkv',
    '.m4v',
  };

  /// 需要交给播放器按流处理的播放清单扩展名。
  static const Set<String> videoStreamExtensions = <String>{'.m3u8'};

  final String type;
  final String url;

  /// 后端代理后的展示地址；为空时直接用 [url]。
  final String displayUrl;

  bool get isVideo => type == 'video';

  /// 视频条目的播放方式；图片或无法识别的地址按播放页处理。
  GalleryVideoKind get videoKind {
    if (!isVideo) {
      return GalleryVideoKind.embed;
    }
    final uri = Uri.tryParse(url);
    if (uri == null) {
      return GalleryVideoKind.embed;
    }
    final extension = _pathExtension(uri.path);
    if (videoFileExtensions.contains(extension)) {
      return GalleryVideoKind.file;
    }
    if (videoStreamExtensions.contains(extension)) {
      return GalleryVideoKind.hls;
    }
    return GalleryVideoKind.embed;
  }

  /// 是否是需要交给播放器的直链媒体（普通文件或 HLS）。
  bool get isDirectVideo => videoKind != GalleryVideoKind.embed;

  /// 是否是能原样保存成单个文件的视频。
  bool get isDownloadableVideo => videoKind == GalleryVideoKind.file;

  static String _pathExtension(String path) {
    final slash = path.lastIndexOf('/');
    final dot = path.lastIndexOf('.');
    if (dot <= slash || dot == path.length - 1) {
      return '';
    }
    return path.substring(dot).toLowerCase();
  }

  /// 图片实际加载地址：代理地址优先。
  String get imageUrl => displayUrl.isNotEmpty ? displayUrl : url;

  GalleryMedia copyWith({String? displayUrl}) {
    return GalleryMedia(
      type: type,
      url: url,
      displayUrl: displayUrl ?? this.displayUrl,
    );
  }

  factory GalleryMedia.fromJson(
    Map<String, dynamic> json, {
    String Function(String url)? resolveUrl,
  }) {
    final rawDisplayUrl = json['displayUrl'] as String? ?? '';
    return GalleryMedia(
      type: (json['type'] as String? ?? 'image').toLowerCase(),
      url: json['url'] as String? ?? '',
      displayUrl: resolveUrl == null
          ? rawDisplayUrl
          : resolveUrl(rawDisplayUrl),
    );
  }
}

/// 图集详情。
class GalleryDetail {
  const GalleryDetail({
    required this.title,
    required this.items,
    this.cover = '',
    this.total = 0,
    this.bookmarkCount,
    this.viewCount,
    this.sourceUrl = '',
  });

  final String title;
  final String cover;
  final int total;
  final int? bookmarkCount;
  final int? viewCount;
  final String sourceUrl;
  final List<GalleryMedia> items;

  List<GalleryMedia> get images =>
      items.where((item) => !item.isVideo && item.url.isNotEmpty).toList();

  List<GalleryMedia> get videos =>
      items.where((item) => item.isVideo && item.url.isNotEmpty).toList();

  bool get hasContent => items.isNotEmpty;

  factory GalleryDetail.fromJson(
    Map<String, dynamic> json, {
    String Function(String url)? resolveUrl,
  }) {
    return GalleryDetail(
      title: json['title'] as String? ?? '',
      cover: json['cover'] as String? ?? '',
      total: _asInt(json['total']) ?? 0,
      bookmarkCount: _asInt(json['bookmarkCount']),
      viewCount: _asInt(json['viewCount']),
      sourceUrl: json['sourceUrl'] as String? ?? '',
      items: (json['items'] as List<dynamic>? ?? <dynamic>[])
          .whereType<Map<String, dynamic>>()
          .map((item) => GalleryMedia.fromJson(item, resolveUrl: resolveUrl))
          .toList(),
    );
  }
}

int? _asInt(Object? value) {
  if (value is int) {
    return value;
  }
  if (value is num) {
    return value.toInt();
  }
  return int.tryParse(value?.toString() ?? '');
}
