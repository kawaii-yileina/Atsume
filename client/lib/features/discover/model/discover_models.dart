import '../../mine/model/mine_models.dart';

/// 发现页的一个番剧条目，对应后端 `DiscoverAnimeVO`。
class DiscoverAnime {
  const DiscoverAnime({
    required this.bangumiId,
    required this.title,
    this.originalTitle = '',
    this.coverUrl = '',
    this.score = 0,
    this.doing = 0,
    this.rated = 0,
    this.airDate = '',
    this.totalEpisodes = 0,
    this.genres = const <String>[],
    this.sources = const <String>[],
    this.regions = const <String>[],
    this.detailUrl = '',
  });

  final int bangumiId;
  final String title;
  final String originalTitle;
  final String coverUrl;
  final double score;
  final int doing;

  /// 评分人数；日历接口没有这个字段时为 0。
  final int rated;

  final String airDate;

  /// 总集数；0 表示接口没给，卡片不显示这一项。
  final int totalEpisodes;

  /// 题材标签，例如奇幻、战斗。
  final List<String> genres;

  /// 来源标签，例如漫画改、原创。
  final List<String> sources;

  /// 地区标签，例如日本、中国。
  final List<String> regions;

  final String detailUrl;

  /// 卡片副标题：总集数（有才显示）和评分；评分缺失时明确写“暂无评分”。
  /// 在追人数单独右对齐，否则窄卡片上「12 话 · 6.3 分 · 4331 人在追」一定会被截断。
  String get metaLine {
    final parts = <String>[
      if (totalEpisodes > 0) '$totalEpisodes 话',
      score > 0 ? '${score.toStringAsFixed(1)} 分' : '暂无评分',
    ];
    return parts.join(' · ');
  }

  /// 在追人数，没人追时返回空串，卡片不占位置。
  String get doingLine => doing > 0 ? '${_doingText(doing)}人追' : '';

  /// 评分人数，往季卡片用它解释排序；没人评分时返回空串。
  String get ratedLine => rated > 0 ? '${_countText(rated)}人评' : '';

  /// 上映年份，从 `airDate` 前四位解析；解析不出时返回 0。
  int get year {
    if (airDate.length < 4) {
      return 0;
    }
    return int.tryParse(airDate.substring(0, 4)) ?? 0;
  }

  /// 卡片最多展示两个标签：先题材，再来源；都没有时整行留空，保持网格对齐。
  List<String> get cardTags => <String>[...genres, ...sources].take(2).toList();

  String _doingText(int value) => '${_countText(value)} ';

  /// 人数超过一万时缩写成「1.4 万」，避免卡片元信息被长数字挤满。
  String _countText(int value) {
    if (value >= 10000) {
      return '${(value / 10000).toStringAsFixed(1)} 万';
    }
    return '$value';
  }

  factory DiscoverAnime.fromJson(
    Map<String, dynamic> json, {
    String Function(String url)? resolveCover,
  }) {
    final cover = json['coverUrl'] as String? ?? '';
    return DiscoverAnime(
      bangumiId: (json['bangumiId'] as num?)?.toInt() ?? 0,
      title: json['title'] as String? ?? '',
      originalTitle: json['originalTitle'] as String? ?? '',
      coverUrl: resolveCover == null ? cover : resolveCover(cover),
      score: (json['score'] as num?)?.toDouble() ?? 0,
      doing: (json['doing'] as num?)?.toInt() ?? 0,
      rated: (json['rated'] as num?)?.toInt() ?? 0,
      airDate: json['airDate'] as String? ?? '',
      totalEpisodes: (json['totalEpisodes'] as num?)?.toInt() ?? 0,
      genres: _stringList(json['genres']),
      sources: _stringList(json['sources']),
      regions: _stringList(json['regions']),
      detailUrl: json['detailUrl'] as String? ?? '',
    );
  }

  static List<String> _stringList(Object? value) {
    if (value is! List) {
      return const <String>[];
    }
    return value
        .map((item) => item.toString())
        .where((item) => item.isNotEmpty)
        .toList(growable: false);
  }

  /// 写入本地快照时使用；字段与后端接口保持一致，便于直接复用 [DiscoverAnime.fromJson]。
  Map<String, Object?> toJson() {
    return <String, Object?>{
      'bangumiId': bangumiId,
      'title': title,
      'originalTitle': originalTitle,
      'coverUrl': coverUrl,
      'score': score,
      'doing': doing,
      'rated': rated,
      'airDate': airDate,
      'totalEpisodes': totalEpisodes,
      'genres': genres,
      'sources': sources,
      'regions': regions,
      'detailUrl': detailUrl,
    };
  }
}

/// 番剧区的三个视图：今日放送、本季热门和往季番剧。
///
/// 三个内容量都很大，放在同一页会互相挤占；分成页签后各自都能占满首屏。
enum DiscoverFeedSection {
  today('今日放送'),
  hot('本季热门'),
  archive('往季番剧');

  const DiscoverFeedSection(this.label);

  final String label;
}

/// 发现页的一级内容类型。第一版只有番剧和影视，小说/漫画后续续在这一排。
enum DiscoverContentType {
  anime('番剧'),
  drama('影视');

  const DiscoverContentType(this.label);

  final String label;
}

/// 影视最近更新的分类。
enum DramaCategory {
  all('全部'),
  movie('电影'),
  series('连续剧');

  const DramaCategory(this.label);

  final String label;
}

/// 发现页的一条影视最近更新，对应后端 `DiscoverDramaVO`。
///
/// 资源站只给更新进度和清晰度说明，不给评分；卡片因此不显示评分，
/// 也不把“HD国语”硬解释成集数。
class DiscoverDrama {
  const DiscoverDrama({
    required this.vodId,
    required this.title,
    this.originalTitle = '',
    this.coverUrl = '',
    this.category = '',
    this.typeName = '',
    this.remarks = '',
    this.year = '',
    this.area = '',
    this.updatedAt = '',
    this.detailUrl = '',
  });

  final int vodId;
  final String title;
  final String originalTitle;
  final String coverUrl;

  /// movie / series。
  final String category;

  /// 资源站类型名，例如动作片、国产剧。
  final String typeName;

  /// 更新进度或清晰度说明，例如“更新至第 12 集”“HD国语”。
  final String remarks;

  final String year;
  final String area;
  final String updatedAt;
  final String detailUrl;

  bool get isMovie => category == 'movie';

  String get categoryLabel => isMovie ? '电影' : '剧集';

  /// 元信息行：类型 + 更新进度；没有进度时只显示类型。
  String get metaLine =>
      remarks.isEmpty ? categoryLabel : '$categoryLabel · $remarks';

  /// 年份和地区；缺一项时只显示另一项。
  String get regionLine {
    final parts = <String>[
      if (year.isNotEmpty) year,
      if (area.isNotEmpty) area,
    ];
    return parts.join(' · ');
  }

  /// 卡片右下角的更新时间，只显示到日，避免窄卡片被时间挤满。
  String get updatedText {
    if (updatedAt.isEmpty) {
      return '';
    }
    final parsed = DateTime.tryParse(updatedAt);
    if (parsed == null) {
      return updatedAt;
    }
    String two(int value) => value.toString().padLeft(2, '0');
    return '${two(parsed.month)}-${two(parsed.day)}';
  }

  bool matches(DramaCategory selected) {
    return switch (selected) {
      DramaCategory.all => true,
      DramaCategory.movie => isMovie,
      DramaCategory.series => !isMovie,
    };
  }

  factory DiscoverDrama.fromJson(
    Map<String, dynamic> json, {
    String Function(String url)? resolveCover,
  }) {
    final cover = json['coverUrl'] as String? ?? '';
    return DiscoverDrama(
      vodId: (json['vodId'] as num?)?.toInt() ?? 0,
      title: json['title'] as String? ?? '',
      originalTitle: json['originalTitle'] as String? ?? '',
      coverUrl: resolveCover == null ? cover : resolveCover(cover),
      category: json['category'] as String? ?? '',
      typeName: json['typeName'] as String? ?? '',
      remarks: json['remarks'] as String? ?? '',
      year: json['year'] as String? ?? '',
      area: json['area'] as String? ?? '',
      updatedAt: json['updatedAt'] as String? ?? '',
      detailUrl: json['detailUrl'] as String? ?? '',
    );
  }
}

/// 发现页的影视数据，对应后端 `DiscoverDramaFeedVO`。
class DiscoverDramaFeed {
  const DiscoverDramaFeed({
    this.updatedAt = '',
    this.stale = false,
    this.error,
    this.items = const <DiscoverDrama>[],
  });

  final String updatedAt;
  final bool stale;
  final String? error;
  final List<DiscoverDrama> items;

  List<DiscoverDrama> itemsOf(DramaCategory category) =>
      items.where((item) => item.matches(category)).toList(growable: false);

  factory DiscoverDramaFeed.fromJson(
    Map<String, dynamic> json, {
    String Function(String url)? resolveCover,
  }) {
    final items = (json['items'] as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map((item) => DiscoverDrama.fromJson(item, resolveCover: resolveCover))
        .toList();
    final error = json['error'] as String?;
    return DiscoverDramaFeed(
      updatedAt: json['updatedAt'] as String? ?? '',
      stale: json['stale'] as bool? ?? false,
      error: error == null || error.isEmpty ? null : error,
      items: items,
    );
  }
}

/// 放送表里的一天，weekday 为 1 到 7。
class DiscoverDay {
  const DiscoverDay({
    required this.weekday,
    this.items = const <DiscoverAnime>[],
  });

  final int weekday;
  final List<DiscoverAnime> items;

  factory DiscoverDay.fromJson(
    Map<String, dynamic> json, {
    String Function(String url)? resolveCover,
  }) {
    final items = (json['items'] as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map((item) => DiscoverAnime.fromJson(item, resolveCover: resolveCover))
        .toList();
    return DiscoverDay(
      weekday: (json['weekday'] as num?)?.toInt() ?? 1,
      items: items,
    );
  }
}

/// 发现页的番剧数据，对应后端 `DiscoverAnimeFeedVO`。
class DiscoverFeed {
  const DiscoverFeed({
    this.updatedAt = '',
    this.stale = false,
    this.error,
    this.week = const <DiscoverDay>[],
    this.hot = const <DiscoverAnime>[],
    this.continueWatching = const <ProgressEntry>[],
    this.watchingKeys = const <String>{},
  });

  final String updatedAt;
  final bool stale;
  final String? error;
  final List<DiscoverDay> week;
  final List<DiscoverAnime> hot;
  final List<ProgressEntry> continueWatching;
  final Set<String> watchingKeys;

  bool get hasContent =>
      hot.isNotEmpty || week.any((day) => day.items.isNotEmpty);

  List<DiscoverAnime> itemsOf(int weekday) {
    for (final day in week) {
      if (day.weekday == weekday) {
        return day.items;
      }
    }
    return const <DiscoverAnime>[];
  }

  factory DiscoverFeed.fromJson(
    Map<String, dynamic> json, {
    String Function(String url)? resolveCover,
  }) {
    final week = (json['week'] as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map((day) => DiscoverDay.fromJson(day, resolveCover: resolveCover))
        .toList();
    final hot = (json['hot'] as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map((item) => DiscoverAnime.fromJson(item, resolveCover: resolveCover))
        .toList();
    final continueWatching =
        (json['continueWatching'] as List<dynamic>? ?? <dynamic>[])
            .whereType<Map<String, dynamic>>()
            .map(ProgressEntry.fromJson)
            .toList();
    final watchingKeys = (json['watchingKeys'] as List<dynamic>? ?? <dynamic>[])
        .map((key) => key.toString())
        .where((key) => key.isNotEmpty)
        .toSet();
    final error = json['error'] as String?;
    return DiscoverFeed(
      updatedAt: json['updatedAt'] as String? ?? '',
      stale: json['stale'] as bool? ?? false,
      error: error == null || error.isEmpty ? null : error,
      week: week,
      hot: hot,
      continueWatching: continueWatching,
      watchingKeys: watchingKeys,
    );
  }
}

/// 往季番剧数据，对应后端 `DiscoverArchiveFeedVO`。
///
/// 年份由前端多选，合并结果已经由后端排好序；这里只负责解析，
/// 不再按年份重排，避免前端和后端的排序口径出现两套。
class DiscoverArchiveFeed {
  const DiscoverArchiveFeed({
    this.updatedAt = '',
    this.stale = false,
    this.error,
    this.items = const <DiscoverAnime>[],
    this.pages = 0,
    this.hasMore = false,
    this.failedYears = const <int>[],
    this.availableYears = const <int>[],
  });

  final String updatedAt;
  final bool stale;
  final String? error;
  final List<DiscoverAnime> items;

  /// 本次每个年份实际覆盖的页数。
  final int pages;

  /// 是否还能继续加载更多年份数据。
  final bool hasMore;

  /// 没取到数据的年份，用于在页面上单独提示。
  final List<int> failedYears;

  /// 可选年份，降序。
  final List<int> availableYears;

  factory DiscoverArchiveFeed.fromJson(
    Map<String, dynamic> json, {
    String Function(String url)? resolveCover,
  }) {
    final items = (json['items'] as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map((item) => DiscoverAnime.fromJson(item, resolveCover: resolveCover))
        .toList();
    final failedYears = (json['failedYears'] as List<dynamic>? ?? <dynamic>[])
        .whereType<num>()
        .map((year) => year.toInt())
        .toList();
    final availableYears =
        (json['availableYears'] as List<dynamic>? ?? <dynamic>[])
            .whereType<num>()
            .map((year) => year.toInt())
            .toList();
    final error = json['error'] as String?;
    return DiscoverArchiveFeed(
      updatedAt: json['updatedAt'] as String? ?? '',
      stale: json['stale'] as bool? ?? false,
      error: error == null || error.isEmpty ? null : error,
      items: items,
      pages: (json['pages'] as num?)?.toInt() ?? 0,
      hasMore: json['hasMore'] as bool? ?? false,
      failedYears: failedYears,
      availableYears: availableYears,
    );
  }
}
