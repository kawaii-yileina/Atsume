/// 搜索与作品详情支持的内容类型。
///
/// 只映射后端已有的 `novel / comic / anime / drama`，不把图片、网页混进来，
/// 避免搜索页在两种完全不同的结果形态之间切换。
enum WorkType {
  anime('anime', '番剧'),
  drama('drama', '影视'),
  novel('novel', '小说'),
  comic('comic', '漫画');

  const WorkType(this.value, this.label);

  final String value;
  final String label;

  /// Alpha 阶段实际展示在搜索筛选里的类型。
  ///
  /// 小说/漫画目前只有搜索、详情和目录，章节点击交给系统浏览器，
  /// 没有内置阅读器；先不放入口，避免用户以为阅读体验已经完成。
  static List<WorkType> get visible => values
      .where((type) => type != WorkType.novel && type != WorkType.comic)
      .toList(growable: false);
}

/// 一个可搜索来源。来自 `/api/search/sources`。
class CatalogSource {
  const CatalogSource({required this.name, required this.displayName});

  final String name;
  final String displayName;
}

/// 搜索结果里的作品摘要。字段与后端 `WorkItem` 对齐。
class WorkItem {
  const WorkItem({
    required this.contentType,
    required this.title,
    required this.detailUrl,
    this.originalTitle = '',
    this.coverUrl = '',
    this.description = '',
    this.year,
    this.region = '',
    this.status = '',
    this.totalUnits,
    this.latestUnit = '',
    this.sourceName = '',
    this.sourceUrl = '',
    this.attributes = const <String, Object?>{},
  });

  final String contentType;
  final String title;
  final String originalTitle;
  final String coverUrl;
  final String description;
  final int? year;
  final String region;

  /// ONGOING / COMPLETED / 空
  final String status;

  final int? totalUnits;
  final String latestUnit;
  final String sourceName;
  final String sourceUrl;
  final String detailUrl;
  final Map<String, Object?> attributes;

  WorkType get type => WorkType.values.firstWhere(
    (item) => item.value == contentType,
    orElse: () => WorkType.anime,
  );

  /// 单条结果的来源评分；后端没有 Bangumi 评分，只有脚本源可能带这个字段。
  String get sourceScore {
    final value = attributes['score'];
    if (value == null) {
      return '';
    }
    final text = value.toString().trim();
    return double.tryParse(text) == null ? '' : text;
  }

  /// 集数展示：后端不同脚本会给 totalUnits 或 latestUnit，按优先级降级。
  String get episodeText {
    if (totalUnits != null && totalUnits! > 0) {
      return '$totalUnits 集';
    }
    if (latestUnit.isNotEmpty) {
      return latestUnit;
    }
    return '';
  }

  String get statusText => switch (status) {
    'ONGOING' => '连载中',
    'COMPLETED' => '已完结',
    _ => '',
  };

  factory WorkItem.fromJson(Map<String, dynamic> json) {
    return WorkItem(
      contentType: (json['contentType'] as String? ?? '').toLowerCase(),
      title: json['title'] as String? ?? '',
      originalTitle: json['originalTitle'] as String? ?? '',
      coverUrl: json['coverUrl'] as String? ?? '',
      description: json['description'] as String? ?? '',
      year: _asInt(json['year']),
      region: json['region'] as String? ?? '',
      status: json['status'] as String? ?? '',
      totalUnits: _asInt(json['totalUnits']),
      latestUnit: json['latestUnit'] as String? ?? '',
      sourceName: json['sourceName'] as String? ?? '',
      sourceUrl: json['sourceUrl'] as String? ?? '',
      detailUrl: json['detailUrl'] as String? ?? '',
      attributes: json['attributes'] is Map
          ? Map<String, Object?>.from(json['attributes'] as Map)
          : const <String, Object?>{},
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

/// 单个来源在最近一次搜索中的健康状态。
///
/// 后端只返回失败、降级或等待验证的来源；健康来源不会出现在列表里。
class SearchSourceHealth {
  const SearchSourceHealth({
    required this.name,
    required this.displayName,
    this.status = '',
    this.failureCount = 0,
    this.lastFailureReason = '',
    this.lastFailureStage = '',
    this.verificationPending = false,
  });

  final String name;
  final String displayName;

  /// HEALTHY / WATCH / DEGRADED / UNAVAILABLE / VERIFICATION
  final String status;
  final int failureCount;
  final String lastFailureReason;
  final String lastFailureStage;
  final bool verificationPending;

  String get statusText => switch (status) {
    'WATCH' => '最近失败',
    'DEGRADED' => '连续失败',
    'UNAVAILABLE' => '暂时冷却',
    'VERIFICATION' => '需要人机验证',
    _ => '状态异常',
  };

  String get reasonText {
    if (verificationPending) {
      return '需要完成人机验证';
    }
    final reason = lastFailureReason.trim();
    return reason.isEmpty ? statusText : '$statusText：$reason';
  }

  factory SearchSourceHealth.fromJson(Map<String, dynamic> json) {
    return SearchSourceHealth(
      name: json['name'] as String? ?? '',
      displayName:
          json['displayName'] as String? ?? json['name'] as String? ?? '',
      status: json['status'] as String? ?? '',
      failureCount: (json['failureCount'] as num?)?.toInt() ?? 0,
      lastFailureReason: json['lastFailureReason'] as String? ?? '',
      lastFailureStage: json['lastFailureStage'] as String? ?? '',
      verificationPending: json['verificationPending'] as bool? ?? false,
    );
  }
}

/// 一页搜索结果。`total` 对脚本源可能只是当前页的估计值。
class WorkSearchPage {
  const WorkSearchPage({
    required this.items,
    required this.total,
    required this.current,
    required this.pageSize,
    this.sourceWarnings = const <SearchSourceHealth>[],
  });

  final List<WorkItem> items;
  final int total;
  final int current;
  final int pageSize;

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

/// 详情里的章节 / 剧集。
class WorkUnit {
  const WorkUnit({
    required this.title,
    this.type = '',
    this.index,
    this.url = '',
    this.publishedAt = '',
  });

  final String type;
  final int? index;
  final String title;
  final String url;
  final String publishedAt;

  String get label {
    if (title.isNotEmpty) {
      return title;
    }
    if (index != null) {
      return '第 $index 集';
    }
    return '未命名';
  }

  factory WorkUnit.fromJson(Map<String, dynamic> json) {
    return WorkUnit(
      type: json['type'] as String? ?? '',
      index: _asInt(json['index']),
      title: json['title'] as String? ?? '',
      url: json['url'] as String? ?? '',
      publishedAt: json['publishedAt'] as String? ?? '',
    );
  }
}

/// 作品资源入口，播放只用 `kind == WATCH`。
class WorkResource {
  const WorkResource({
    required this.url,
    this.kind = '',
    this.quality = '',
    this.language = '',
  });

  final String kind;
  final String url;
  final String quality;
  final String language;

  factory WorkResource.fromJson(Map<String, dynamic> json) {
    return WorkResource(
      kind: json['kind'] as String? ?? '',
      url: json['url'] as String? ?? '',
      quality: json['quality'] as String? ?? '',
      language: json['language'] as String? ?? '',
    );
  }
}

/// Bangumi 元数据。只在详情接口返回，搜索行不逐条请求。
class AnimeMeta {
  const AnimeMeta({
    required this.name,
    required this.nameCn,
    required this.summary,
    required this.score,
    required this.rank,
    required this.votes,
    required this.tags,
    this.bangumiId = 0,
    this.tagStats = const <AnimeTagStat>[],
    this.ratingCounts = const <int>[],
    this.coverUrl = '',
    this.airDate = '',
    this.totalEpisodes,
    this.comments = const <AnimeComment>[],
  });

  final String name;
  final String nameCn;
  final String summary;
  final double score;
  final int rank;
  final int votes;
  final List<String> tags;

  /// Bangumi 条目编号；0 表示这条元数据没有匹配到条目。
  final int bangumiId;

  /// 带人数的标签；新详情页用它按热度展示全部标签。
  final List<AnimeTagStat> tagStats;

  /// 1 到 10 分的评分人数，下标 0 对应 1 分。
  final List<int> ratingCounts;

  final String coverUrl;
  final String airDate;
  final int? totalEpisodes;
  final List<AnimeComment> comments;

  String get displayName => nameCn.isNotEmpty ? nameCn : name;

  factory AnimeMeta.fromJson(Map<String, dynamic> json) {
    return AnimeMeta(
      name: json['name'] as String? ?? '',
      nameCn: json['nameCn'] as String? ?? '',
      summary: json['summary'] as String? ?? '',
      score: (json['score'] as num?)?.toDouble() ?? 0,
      rank: _asInt(json['rank']) ?? 0,
      votes: _asInt(json['votes']) ?? 0,
      tags: (json['tags'] as List<dynamic>? ?? <dynamic>[])
          .map((tag) => tag.toString())
          .toList(),
      bangumiId: _asInt(json['bangumiId']) ?? 0,
      tagStats: (json['tagStats'] as List<dynamic>? ?? <dynamic>[])
          .whereType<Map<String, dynamic>>()
          .map(AnimeTagStat.fromJson)
          .toList(),
      ratingCounts: (json['ratingCounts'] as List<dynamic>? ?? <dynamic>[])
          .map((count) => _asInt(count) ?? 0)
          .toList(),
      coverUrl: json['coverUrl'] as String? ?? '',
      airDate: json['airDate'] as String? ?? '',
      totalEpisodes: _asInt(json['totalEpisodes']),
      comments: (json['comments'] as List<dynamic>? ?? <dynamic>[])
          .whereType<Map<String, dynamic>>()
          .map(AnimeComment.fromJson)
          .toList(),
    );
  }
}

/// Bangumi 标签及其人数。
class AnimeTagStat {
  const AnimeTagStat({required this.name, required this.count});

  final String name;
  final int count;

  factory AnimeTagStat.fromJson(Map<String, dynamic> json) {
    return AnimeTagStat(
      name: json['name'] as String? ?? '',
      count: _asInt(json['count']) ?? 0,
    );
  }
}

class AnimeComment {
  const AnimeComment({
    this.id = 0,
    required this.userName,
    required this.content,
    required this.rate,
    this.avatarUrl = '',
    this.updatedAt = 0,
  });

  final int id;
  final String userName;
  final String content;
  final int rate;
  final String avatarUrl;

  /// Bangumi 返回的秒级时间戳。
  final int updatedAt;

  factory AnimeComment.fromJson(Map<String, dynamic> json) {
    return AnimeComment(
      id: _asInt(json['id']) ?? 0,
      userName: json['userName'] as String? ?? '',
      content: json['comment'] as String? ?? '',
      rate: _asInt(json['rate']) ?? 0,
      avatarUrl: json['avatarUrl'] as String? ?? '',
      updatedAt: _asInt(json['updatedAt']) ?? 0,
    );
  }
}

/// 吐槽分页。
class AnimeCommentPage {
  const AnimeCommentPage({
    required this.total,
    required this.offset,
    required this.limit,
    required this.hasMore,
    required this.items,
  });

  final int total;
  final int offset;
  final int limit;
  final bool hasMore;
  final List<AnimeComment> items;

  factory AnimeCommentPage.fromJson(Map<String, dynamic> json) {
    return AnimeCommentPage(
      total: _asInt(json['total']) ?? 0,
      offset: _asInt(json['offset']) ?? 0,
      limit: _asInt(json['limit']) ?? 0,
      hasMore: json['hasMore'] as bool? ?? false,
      items: (json['items'] as List<dynamic>? ?? <dynamic>[])
          .whereType<Map<String, dynamic>>()
          .map(AnimeComment.fromJson)
          .toList(),
    );
  }
}

/// Bangumi 角色。
class AnimeCharacter {
  const AnimeCharacter({
    required this.id,
    required this.name,
    required this.relation,
    required this.avatarUrl,
    required this.actorName,
  });

  final int id;
  final String name;
  final String relation;
  final String avatarUrl;
  final String actorName;

  factory AnimeCharacter.fromJson(Map<String, dynamic> json) {
    return AnimeCharacter(
      id: _asInt(json['id']) ?? 0,
      name: json['name'] as String? ?? '',
      relation: json['relation'] as String? ?? '',
      avatarUrl: json['avatarUrl'] as String? ?? '',
      actorName: json['actorName'] as String? ?? '',
    );
  }
}

/// 作品详情。
class WorkDetail {
  const WorkDetail({
    required this.summary,
    required this.units,
    required this.resources,
    this.animeMeta,
  });

  final WorkItem summary;
  final List<WorkUnit> units;
  final List<WorkResource> resources;
  final AnimeMeta? animeMeta;

  List<WorkResource> get watchResources => resources
      .where((item) => item.kind == 'WATCH' && item.url.isNotEmpty)
      .toList();

  factory WorkDetail.fromJson(Map<String, dynamic> json) {
    return WorkDetail(
      summary: WorkItem.fromJson(
        (json['summary'] as Map<String, dynamic>? ?? <String, dynamic>{}),
      ),
      units: (json['units'] as List<dynamic>? ?? <dynamic>[])
          .whereType<Map<String, dynamic>>()
          .map(WorkUnit.fromJson)
          .toList(),
      resources: (json['resources'] as List<dynamic>? ?? <dynamic>[])
          .whereType<Map<String, dynamic>>()
          .map(WorkResource.fromJson)
          .toList(),
      animeMeta: json['animeMeta'] is Map<String, dynamic>
          ? AnimeMeta.fromJson(json['animeMeta'] as Map<String, dynamic>)
          : null,
    );
  }
}

/// 流式探源事件。对应 `/api/work/sources/stream` 的 `source` 事件。
class SourceProbe {
  const SourceProbe({
    required this.stage,
    required this.sourceName,
    required this.detailUrl,
    this.workTitle = '',
    this.scriptName = '',
    this.available,
    this.latencyMs = 0,
    this.message = '',
    this.units = const <WorkUnit>[],
    this.resources = const <WorkResource>[],
    this.requiresVerification = false,
    this.verificationUrl = '',
    this.verificationSource = '',
  });

  final String stage;
  final String sourceName;
  final String scriptName;
  final String detailUrl;

  /// 对应来源搜索到的作品名，用来确认译名是否指同一部作品。
  final String workTitle;

  final bool? available;
  final int latencyMs;
  final String message;
  final List<WorkUnit> units;
  final List<WorkResource> resources;

  /// 该来源是否卡在滑块、点选或 Turnstile 等人机验证上。
  final bool requiresVerification;

  /// 需要用户完成验证的页面地址。
  final String verificationUrl;

  /// 需要验证的脚本名；验证完成后 Cookie 按它保存。
  final String verificationSource;

  bool get isDiscovered => stage == 'DISCOVERED';
  bool get isReady => stage == 'READY' && available == true;
  bool get isFailed => stage == 'FAILED';

  /// 验证会话使用的脚本名；旧后端没有该字段时退回脚本名或来源名。
  String get verifySource => verificationSource.isNotEmpty
      ? verificationSource
      : (scriptName.isNotEmpty ? scriptName : sourceName);

  /// 验证会话使用的页面；旧后端没有该字段时退回来源详情页。
  String get verifyUrl =>
      verificationUrl.isNotEmpty ? verificationUrl : detailUrl;

  /// 这个来源能点开播放的条目数。没有剧集时，一条 WATCH 资源也算一条。
  int get entryCount {
    if (units.isNotEmpty) {
      return units.length;
    }
    return resources
        .where((item) => item.kind == 'WATCH' && item.url.isNotEmpty)
        .length;
  }

  bool get hasEntries => entryCount > 0;

  String get statusLabel {
    if (requiresVerification) {
      return '需要验证';
    }
    if (isDiscovered) {
      return '探测中';
    }
    if (isReady) {
      return hasEntries ? '$entryCount 条' : '无结果';
    }
    if (isFailed) {
      return '检索失败';
    }
    return '探测中';
  }

  factory SourceProbe.fromJson(Map<String, dynamic> json) {
    return SourceProbe(
      stage: json['stage'] as String? ?? '',
      sourceName: json['sourceName'] as String? ?? '',
      scriptName: json['scriptName'] as String? ?? '',
      detailUrl: json['detailUrl'] as String? ?? '',
      workTitle: json['workTitle'] as String? ?? '',
      available: json['available'] as bool?,
      latencyMs: _asInt(json['latencyMs']) ?? 0,
      message: json['message'] as String? ?? '',
      units: (json['units'] as List<dynamic>? ?? <dynamic>[])
          .whereType<Map<String, dynamic>>()
          .map(WorkUnit.fromJson)
          .toList(),
      resources: (json['resources'] as List<dynamic>? ?? <dynamic>[])
          .whereType<Map<String, dynamic>>()
          .map(WorkResource.fromJson)
          .toList(),
      requiresVerification: json['requiresVerification'] as bool? ?? false,
      verificationUrl: json['verificationUrl'] as String? ?? '',
      verificationSource: json['verificationSource'] as String? ?? '',
    );
  }
}

/// 人工验证会话。对应 `/api/search/captcha/sessions`。
class CaptchaSession {
  const CaptchaSession({
    required this.id,
    required this.source,
    required this.url,
    required this.status,
    required this.message,
  });

  final String id;
  final String source;
  final String url;

  /// PENDING / VERIFIED / EXPIRED
  final String status;
  final String message;

  bool get isVerified => status == 'VERIFIED';
  bool get isExpired => status == 'EXPIRED';

  factory CaptchaSession.fromJson(Map<String, dynamic> json) {
    return CaptchaSession(
      id: json['id'] as String? ?? '',
      source: json['source'] as String? ?? '',
      url: json['url'] as String? ?? '',
      status: json['status'] as String? ?? '',
      message: json['message'] as String? ?? '',
    );
  }
}
