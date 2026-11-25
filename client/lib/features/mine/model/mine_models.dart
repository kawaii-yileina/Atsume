import '../../favorites/model/favorite_status.dart';

/// 「我的」页的内容分区。
enum MineSection {
  favorites('收藏'),
  progress('观看记录'),
  downloads('下载');

  const MineSection(this.label);

  final String label;
}

/// 一条收藏记录，对应后端 `FavoriteItemVO`。
class FavoriteEntry {
  const FavoriteEntry({
    required this.id,
    required this.contentType,
    required this.source,
    required this.contentKey,
    required this.title,
    this.coverUrl = '',
    this.detailUrl = '',
    this.tags = const <String>[],
    this.status = FavoriteStatus.wish,
    this.createTime = '',
  });

  final int id;
  final String contentType;
  final String source;
  final String contentKey;
  final String title;
  final String coverUrl;
  final String detailUrl;
  final List<String> tags;
  final FavoriteStatus status;
  final String createTime;

  /// 内容类型中文名；未知类型直接显示原始值，避免空白。
  String get typeLabel => switch (contentType) {
    'anime' => '番剧',
    'drama' => '影视',
    'novel' => '小说',
    'comic' => '漫画',
    'album' => '图集',
    'illustration' => '插画',
    'picture' => '图片',
    'web' => '网页',
    _ => contentType,
  };

  bool get isGallery => contentType == 'album' || contentType == 'illustration';

  factory FavoriteEntry.fromJson(Map<String, dynamic> json) {
    final tags = (json['tags'] as List<dynamic>? ?? <dynamic>[])
        .map((tag) => tag.toString())
        .where((tag) => tag.isNotEmpty)
        .toList();
    return FavoriteEntry(
      id: (json['id'] as num?)?.toInt() ?? 0,
      contentType: (json['contentType'] as String? ?? '').toLowerCase(),
      source: json['source'] as String? ?? '',
      contentKey: json['contentKey'] as String? ?? '',
      title: json['title'] as String? ?? '',
      coverUrl: json['coverUrl'] as String? ?? '',
      detailUrl: json['detailUrl'] as String? ?? '',
      tags: tags,
      status: FavoriteStatus.fromValue(json['status'] as String?),
      createTime: json['createTime'] as String? ?? '',
    );
  }
}

/// 一页收藏。
class FavoritePage {
  const FavoritePage({
    required this.items,
    required this.total,
    required this.current,
    required this.pageSize,
  });

  final List<FavoriteEntry> items;
  final int total;
  final int current;
  final int pageSize;

  bool get hasNext => total > current * pageSize;
}

/// 一条观看 / 阅读记录，对应后端 `WatchProgressVO`。
class ProgressEntry {
  const ProgressEntry({
    required this.id,
    required this.contentType,
    required this.contentKey,
    required this.title,
    this.coverUrl = '',
    this.detailUrl = '',
    this.sourceName = '',
    this.unitIndex,
    this.unitTitle = '',
    this.unitUrl = '',
    this.positionSeconds,
    this.durationSeconds,
    this.updateTime = '',
  });

  final int id;
  final String contentType;
  final String contentKey;
  final String title;
  final String coverUrl;
  final String detailUrl;
  final String sourceName;
  final int? unitIndex;
  final String unitTitle;
  final String unitUrl;
  final int? positionSeconds;
  final int? durationSeconds;
  final String updateTime;

  String get typeLabel => switch (contentType) {
    'anime' => '番剧',
    'drama' => '影视',
    'novel' => '小说',
    'comic' => '漫画',
    _ => contentType,
  };

  String get unitSuffix => switch (contentType) {
    'novel' => '章',
    'comic' => '话',
    _ => '集',
  };

  /// “第 3 集”优先用后端存的单元标题，取不到再按序号拼。
  String get unitLabel {
    if (unitTitle.isNotEmpty) {
      return unitTitle;
    }
    if (unitIndex != null && unitIndex! > 0) {
      return '第 $unitIndex $unitSuffix';
    }
    return '';
  }

  factory ProgressEntry.fromJson(Map<String, dynamic> json) {
    return ProgressEntry(
      id: (json['id'] as num?)?.toInt() ?? 0,
      contentType: (json['contentType'] as String? ?? '').toLowerCase(),
      contentKey: json['contentKey'] as String? ?? '',
      title: json['title'] as String? ?? '',
      coverUrl: json['coverUrl'] as String? ?? '',
      detailUrl: json['detailUrl'] as String? ?? '',
      sourceName: json['sourceName'] as String? ?? '',
      unitIndex: (json['unitIndex'] as num?)?.toInt(),
      unitTitle: json['unitTitle'] as String? ?? '',
      unitUrl: json['unitUrl'] as String? ?? '',
      positionSeconds: (json['positionSeconds'] as num?)?.toInt(),
      durationSeconds: (json['durationSeconds'] as num?)?.toInt(),
      updateTime: json['updateTime'] as String? ?? '',
    );
  }
}

/// 一页观看记录。
class ProgressPage {
  const ProgressPage({
    required this.items,
    required this.total,
    required this.current,
    required this.pageSize,
  });

  final List<ProgressEntry> items;
  final int total;
  final int current;
  final int pageSize;

  bool get hasNext => total > current * pageSize;
}

/// 下载目录下的一个作品文件夹。
class DownloadFolderEntry {
  const DownloadFolderEntry({
    required this.path,
    required this.name,
    required this.fileCount,
    required this.totalBytes,
    required this.modifiedAt,
  });

  final String path;
  final String name;
  final int fileCount;
  final int totalBytes;
  final DateTime? modifiedAt;
}
