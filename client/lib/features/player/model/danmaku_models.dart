/// 弹幕源与弹幕数据模型。
///
/// 只描述后端返回的字段，不掺播放器状态；解析时对缺失字段给默认值，
/// 避免镜像或旧版本后端少一个字段就整页失败。
class DanmakuSourceInfo {
  const DanmakuSourceInfo({
    required this.id,
    required this.name,
    required this.enabled,
    required this.message,
  });

  final String id;
  final String name;
  final bool enabled;
  final String message;

  factory DanmakuSourceInfo.fromJson(Map<String, dynamic> json) {
    return DanmakuSourceInfo(
      id: json['id'] as String? ?? '',
      name: json['name'] as String? ?? '',
      enabled: json['enabled'] as bool? ?? false,
      message: json['message'] as String? ?? '',
    );
  }
}

class DanmakuAnime {
  const DanmakuAnime({
    required this.source,
    required this.id,
    required this.title,
    required this.subtitle,
    required this.coverUrl,
    required this.year,
    required this.episodeCount,
  });

  final String source;
  final String id;
  final String title;
  final String subtitle;
  final String coverUrl;
  final String year;
  final int episodeCount;

  factory DanmakuAnime.fromJson(Map<String, dynamic> json) {
    return DanmakuAnime(
      source: json['source'] as String? ?? '',
      id: json['id'] as String? ?? '',
      title: json['title'] as String? ?? '',
      subtitle: json['subtitle'] as String? ?? '',
      coverUrl: json['coverUrl'] as String? ?? '',
      year: json['year'] as String? ?? '',
      episodeCount: (json['episodeCount'] as num?)?.toInt() ?? 0,
    );
  }
}

class DanmakuEpisode {
  const DanmakuEpisode({
    required this.index,
    required this.title,
    required this.id,
    required this.durationSeconds,
  });

  final int index;
  final String title;
  final String id;
  final int durationSeconds;

  factory DanmakuEpisode.fromJson(Map<String, dynamic> json) {
    return DanmakuEpisode(
      index: (json['index'] as num?)?.toInt() ?? 0,
      title: json['title'] as String? ?? '',
      id: json['id'] as String? ?? '',
      durationSeconds: (json['durationSeconds'] as num?)?.toInt() ?? 0,
    );
  }
}

class DanmakuMatch {
  const DanmakuMatch({
    required this.source,
    required this.anime,
    required this.episodes,
    required this.matchedEpisodeIndex,
    required this.message,
  });

  final String source;
  final DanmakuAnime? anime;
  final List<DanmakuEpisode> episodes;
  final int matchedEpisodeIndex;
  final String message;

  bool get hasEpisodes => episodes.isNotEmpty;

  factory DanmakuMatch.fromJson(Map<String, dynamic> json) {
    final anime = json['anime'];
    return DanmakuMatch(
      source: json['source'] as String? ?? '',
      anime: anime is Map<String, dynamic>
          ? DanmakuAnime.fromJson(anime)
          : null,
      episodes: (json['episodes'] as List<dynamic>? ?? <dynamic>[])
          .whereType<Map<String, dynamic>>()
          .map(DanmakuEpisode.fromJson)
          .toList(),
      matchedEpisodeIndex: (json['matchedEpisodeIndex'] as num?)?.toInt() ?? -1,
      message: json['message'] as String? ?? '',
    );
  }
}

class DanmakuComment {
  const DanmakuComment({
    required this.time,
    required this.mode,
    required this.color,
    required this.content,
  });

  /// 相对视频开头的秒数
  final double time;

  /// 1/2/3/6 滚动，4 底部，5 顶部
  final int mode;

  /// 十进制 RGB888
  final int color;

  final String content;

  factory DanmakuComment.fromJson(Map<String, dynamic> json) {
    return DanmakuComment(
      time: (json['time'] as num?)?.toDouble() ?? 0,
      mode: (json['mode'] as num?)?.toInt() ?? 1,
      color: (json['color'] as num?)?.toInt() ?? 0xFFFFFF,
      content: json['content'] as String? ?? '',
    );
  }
}
