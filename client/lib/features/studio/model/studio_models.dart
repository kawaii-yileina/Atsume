/// 脚本工坊的数据模型。
///
/// 这里的字段与后端 VO 一一对应，页面只依赖这些类型，不直接拼 JSON。
library;

/// 工坊左侧分区。
enum StudioSection {
  compose('接入'),
  tasks('任务'),
  revisions('待启用'),
  sources('脚本源'),
  models('模型与凭据');

  const StudioSection(this.label);

  final String label;
}

/// 工坊里的内容类型：把多个脚本类型归到用户能直接理解的分组里。
enum ScriptDomain {
  anime('番剧', <String>['anime']),
  drama('影视', <String>['drama']),
  novel('小说', <String>['novel']),
  comic('漫画', <String>['comic']),
  gallery('图集', <String>['album', 'illustration', 'picture']),
  web('网页', <String>['web']);

  const ScriptDomain(this.label, this.contentTypes);

  final String label;
  final List<String> contentTypes;

  static ScriptDomain? fromContentType(String value) {
    for (final domain in ScriptDomain.values) {
      if (domain.contentTypes.contains(value)) {
        return domain;
      }
    }
    return null;
  }
}

/// 一个来源的健康快照：与后端 `/script/health/{name}` 字段一一对应。
class StudioHealth {
  const StudioHealth({
    this.scriptName = '',
    this.status = 'HEALTHY',
    this.searchFailureCount = 0,
    this.detailFailureCount = 0,
    this.playbackFailureCount = 0,
    this.lastSuccessTime,
    this.lastFailureTime,
    this.lastFailureStage = '',
    this.lastFailureKind = '',
    this.lastFailureReason = '',
    this.lastVerificationTime,
    this.verificationPending = false,
  });

  const StudioHealth.empty() : this();

  final String scriptName;
  final String status;
  final int searchFailureCount;
  final int detailFailureCount;
  final int playbackFailureCount;
  final DateTime? lastSuccessTime;
  final DateTime? lastFailureTime;
  final String lastFailureStage;
  final String lastFailureKind;
  final String lastFailureReason;
  final DateTime? lastVerificationTime;
  final bool verificationPending;

  bool get healthy => status == 'HEALTHY';

  bool get cooling => status == 'UNAVAILABLE';

  String get statusLabel => switch (status) {
    'HEALTHY' => '正常',
    'WATCH' => '最近失败',
    'DEGRADED' => '连续失败',
    'UNAVAILABLE' => '本轮跳过',
    'VERIFICATION' => '需要验证',
    _ => status,
  };

  String get stageLabel => switch (lastFailureStage) {
    'SEARCH' => '搜索',
    'DETAIL' => '详情',
    'PLAYBACK' => '播放解析',
    _ => '',
  };

  String get kindLabel => switch (lastFailureKind) {
    'NETWORK' => '网络或代理不可用',
    'SITE' => '站点返回错误',
    'RATE_LIMIT' => '请求过于频繁',
    'AUTH' => '需要登录或验证',
    'PARSE' => '页面解析失败',
    'SCRIPT' => '脚本执行异常',
    'UNKNOWN' => '原因未识别',
    _ => '',
  };

  factory StudioHealth.fromJson(Map<String, dynamic> json) {
    return StudioHealth(
      scriptName: json['scriptName'] as String? ?? '',
      status: json['status'] as String? ?? 'HEALTHY',
      searchFailureCount: (json['searchFailureCount'] as num?)?.toInt() ?? 0,
      detailFailureCount: (json['detailFailureCount'] as num?)?.toInt() ?? 0,
      playbackFailureCount:
          (json['playbackFailureCount'] as num?)?.toInt() ?? 0,
      lastSuccessTime: parseStudioTime(json['lastSuccessTime'] as String?),
      lastFailureTime: parseStudioTime(json['lastFailureTime'] as String?),
      lastFailureStage: json['lastFailureStage'] as String? ?? '',
      lastFailureKind: json['lastFailureKind'] as String? ?? '',
      lastFailureReason: json['lastFailureReason'] as String? ?? '',
      lastVerificationTime: parseStudioTime(
        json['lastVerificationTime'] as String?,
      ),
      verificationPending: json['verificationPending'] as bool? ?? false,
    );
  }
}

/// 一条脚本源：注册表里的运行态 + 数据库里的管理态合并后的结果。
class StudioSource {
  const StudioSource({
    required this.scriptName,
    required this.displayName,
    required this.searchType,
    this.id,
    this.description = '',
    this.sourceUrl = '',
    this.origin = 'classpath',
    this.location = '',
    this.status = 'ACTIVE',
    this.shadowedBuiltin = false,
    this.requiresAuth = false,
    this.health = const StudioHealth.empty(),
    this.allowedHosts = const <String>[],
    this.lastReloadTime,
  });

  /// 数据库主键；内置源没有记录，为 null。
  final int? id;

  final String scriptName;
  final String displayName;
  final String searchType;
  final String description;
  final String sourceUrl;

  /// classpath / db / file
  final String origin;

  final String location;

  /// ACTIVE / DISABLED
  final String status;

  /// 数据库版本覆盖了同名内置版本
  final bool shadowedBuiltin;

  final bool requiresAuth;

  /// 运行期健康状态；数据库源尚未加载时为空状态。
  final StudioHealth health;

  final List<String> allowedHosts;
  final DateTime? lastReloadTime;

  int get failureCount => health.searchFailureCount;

  bool get editable => id != null;
  bool get builtin => origin == 'classpath';
  bool get active => status == 'ACTIVE';

  String get typeLabel => switch (searchType) {
    'anime' => '番剧',
    'drama' => '影视',
    'novel' => '小说',
    'comic' => '漫画',
    'album' => '图集',
    'illustration' => '插画',
    'picture' => '图片',
    'web' => '网页',
    _ => searchType,
  };

  String get host {
    final uri = Uri.tryParse(sourceUrl);
    return uri?.host ?? '';
  }

  factory StudioSource.fromHealthJson(Map<String, dynamic> json) {
    return StudioSource(
      scriptName: json['name'] as String? ?? '',
      displayName:
          json['displayName'] as String? ?? json['name'] as String? ?? '',
      searchType: json['searchType'] as String? ?? '',
      description: json['description'] as String? ?? '',
      origin: json['origin'] as String? ?? 'classpath',
      location: json['location'] as String? ?? '',
      shadowedBuiltin: json['shadowedBuiltin'] as bool? ?? false,
      requiresAuth: json['requiresAuth'] as bool? ?? false,
      health: StudioHealth.fromJson(<String, dynamic>{
        'scriptName': json['name'],
        'status': json['healthStatus'],
        'searchFailureCount':
            json['searchFailureCount'] ?? json['failureCount'],
        'detailFailureCount': json['detailFailureCount'],
        'playbackFailureCount': json['playbackFailureCount'],
        'lastSuccessTime': json['lastSuccessTime'],
        'lastFailureTime': json['lastFailureTime'],
        'lastFailureStage': json['lastFailureStage'],
        'lastFailureKind': json['lastFailureKind'],
        'lastFailureReason': json['lastFailureReason'],
        'lastVerificationTime': json['lastVerificationTime'],
        'verificationPending': json['verificationPending'],
      }),
      allowedHosts: (json['allowedHosts'] as List<dynamic>? ?? <dynamic>[])
          .map((item) => item.toString())
          .where((item) => item.isNotEmpty)
          .toList(),
    );
  }

  StudioSource mergeDatabase(Map<String, dynamic> json) {
    return StudioSource(
      id: (json['id'] as num?)?.toInt(),
      scriptName: scriptName,
      displayName: (json['displayName'] as String?)?.isNotEmpty == true
          ? json['displayName'] as String
          : displayName,
      searchType: (json['searchType'] as String?)?.isNotEmpty == true
          ? json['searchType'] as String
          : searchType,
      description: json['description'] as String? ?? description,
      sourceUrl: json['sourceUrl'] as String? ?? sourceUrl,
      origin: 'db',
      location: location,
      status: json['status'] as String? ?? 'ACTIVE',
      shadowedBuiltin: shadowedBuiltin,
      requiresAuth: json['requiresAuth'] as bool? ?? requiresAuth,
      health: health,
      allowedHosts: allowedHosts,
      lastReloadTime: parseStudioTime(json['lastReloadTime'] as String?),
    );
  }

  /// 只在数据库里存在的源（已停用，注册表不会装载）。
  factory StudioSource.fromDatabaseJson(Map<String, dynamic> json) {
    return StudioSource(
      id: (json['id'] as num?)?.toInt(),
      scriptName: json['scriptName'] as String? ?? '',
      displayName:
          json['displayName'] as String? ?? json['scriptName'] as String? ?? '',
      searchType: json['searchType'] as String? ?? '',
      description: json['description'] as String? ?? '',
      sourceUrl: json['sourceUrl'] as String? ?? '',
      origin: 'db',
      status: json['status'] as String? ?? 'DISABLED',
      requiresAuth: json['requiresAuth'] as bool? ?? false,
      health: StudioHealth(
        scriptName: json['scriptName'] as String? ?? '',
        status: ((json['failureCount'] as num?)?.toInt() ?? 0) > 0
            ? 'WATCH'
            : 'HEALTHY',
        searchFailureCount: (json['failureCount'] as num?)?.toInt() ?? 0,
      ),
      lastReloadTime: parseStudioTime(json['lastReloadTime'] as String?),
    );
  }

  StudioSource copyWith({int? id, String? status, StudioHealth? health}) {
    return StudioSource(
      id: id ?? this.id,
      scriptName: scriptName,
      displayName: displayName,
      searchType: searchType,
      description: description,
      sourceUrl: sourceUrl,
      origin: origin,
      location: location,
      status: status ?? this.status,
      shadowedBuiltin: shadowedBuiltin,
      requiresAuth: requiresAuth,
      health: health ?? this.health,
      allowedHosts: allowedHosts,
      lastReloadTime: lastReloadTime,
    );
  }
}

/// 脚本开发任务。
class StudioTask {
  const StudioTask({
    required this.id,
    required this.taskNo,
    required this.kind,
    required this.targetUrl,
    required this.status,
    this.sourceScriptName = '',
    this.stage = '',
    this.roundNo = 0,
    this.errorMessage = '',
    this.resumeNode = '',
    this.resumeNodeText = '',
    this.resumeRevisionId = 0,
    this.createTime = '',
    this.updateTime = '',
  });

  final int id;
  final String taskNo;
  final String kind;
  final String targetUrl;
  final String status;
  final String sourceScriptName;
  final String stage;
  final int roundNo;
  final String errorMessage;

  /// 失败后保留的续跑节点；为空表示下次重试重新生成脚本
  final String resumeNode;

  /// 续跑节点的中文名
  final String resumeNodeText;

  /// 续跑时复用的修订 id
  final int resumeRevisionId;

  final String createTime;
  final String updateTime;

  bool get fix => kind == 'FIX';
  bool get running => status == 'QUEUED' || status == 'RUNNING';
  bool get failed => status == 'FAILED';
  bool get succeeded => status == 'SUCCEEDED';
  bool get succeededWithWarning => status == 'SUCCEEDED_WITH_WARNING';
  bool get finishedSuccessfully => succeeded || succeededWithWarning;

  /// 失败任务还有续跑点：重试会复用已有脚本，不调用生成模型
  bool get canResume => failed && resumeNodeText.isNotEmpty;

  /// 当前这轮一启动就是续跑，用于运行中标记
  bool get resuming => running && resumeNodeText.isNotEmpty;

  /// 失败任务行的一句话说明：说清从哪里继续、不会重新生成
  String get resumeHint =>
      canResume ? '从「$resumeNodeText」续跑，不会重新生成' : '';

  String get kindLabel => fix ? '修复' : '接入';

  String get statusLabel => switch (status) {
    'QUEUED' => resuming ? '待续跑' : '排队中',
    'RUNNING' => resuming ? '续跑中' : '执行中',
    'SUCCEEDED' => '已产出',
    'SUCCEEDED_WITH_WARNING' => '已产出·分页未验证',
    'FAILED' => canResume ? '失败·可续跑' : '失败',
    'CANCELED' => '已取消',
    _ => status,
  };

  String get stageLabel => switch (stage) {
    'GENERATE' => '正在生成脚本',
    'STATIC' => '正在检查代码',
    'AI_REVIEW' => '正在安全审核',
    'TEST' => '正在试运行',
    'PAGINATION' => '正在检查翻页',
    'QUALITY' => '正在检查内容质量',
    'SUCCEEDED_WITH_WARNING' => '已完成，分页未验证',
    _ => running ? '准备中' : '',
  };

  String get targetHost {
    final uri = Uri.tryParse(targetUrl);
    return uri?.host ?? targetUrl;
  }

  factory StudioTask.fromJson(Map<String, dynamic> json) {
    return StudioTask(
      id: (json['id'] as num?)?.toInt() ?? 0,
      taskNo: json['taskNo'] as String? ?? '',
      kind: json['kind'] as String? ?? 'NEW',
      targetUrl: json['targetUrl'] as String? ?? '',
      status: json['status'] as String? ?? 'QUEUED',
      sourceScriptName: json['sourceScriptName'] as String? ?? '',
      stage: json['stage'] as String? ?? '',
      roundNo: (json['roundNo'] as num?)?.toInt() ?? 0,
      errorMessage: json['errorMessage'] as String? ?? '',
      resumeNode: json['resumeNode'] as String? ?? '',
      resumeNodeText: json['resumeNodeText'] as String? ?? '',
      resumeRevisionId: (json['resumeRevisionId'] as num?)?.toInt() ?? 0,
      createTime: json['createTime'] as String? ?? '',
      updateTime: json['updateTime'] as String? ?? '',
    );
  }
}

/// AI 产出的脚本修订版本。
class StudioRevision {
  const StudioRevision({
    required this.id,
    required this.scriptName,
    required this.status,
    this.taskId = 0,
    this.taskNo = '',
    this.targetUrl = '',
    this.displayName = '',
    this.kind = 'NEW',
    this.roundNo = 1,
    this.content = '',
    this.staticStatus = '',
    this.staticReport = '',
    this.aiReviewStatus = '',
    this.aiReviewReport = '',
    this.testStatus = '',
    this.testReport = '',
    this.paginationStatus = '',
    this.paginationReport = '',
    this.qualityStatus = '',
    this.qualityReport = '',
    this.createTime = '',
  });

  final int id;
  final int taskId;
  final String taskNo;
  final String targetUrl;
  final String scriptName;
  final String displayName;
  final String kind;
  final int roundNo;
  final String status;
  final String content;
  final String staticStatus;
  final String staticReport;
  final String aiReviewStatus;
  final String aiReviewReport;
  final String testStatus;
  final String testReport;
  final String paginationStatus;
  final String paginationReport;
  final String qualityStatus;
  final String qualityReport;
  final String createTime;

  bool get ready => status == 'READY_TO_APPLY';

  String get title => displayName.isNotEmpty ? displayName : scriptName;

  String get targetHost {
    final uri = Uri.tryParse(targetUrl);
    return uri?.host ?? targetUrl;
  }

  factory StudioRevision.fromJson(Map<String, dynamic> json) {
    return StudioRevision(
      id: (json['id'] as num?)?.toInt() ?? 0,
      taskId: (json['taskId'] as num?)?.toInt() ?? 0,
      taskNo: json['taskNo'] as String? ?? '',
      targetUrl: json['targetUrl'] as String? ?? '',
      scriptName: json['scriptName'] as String? ?? '',
      displayName: json['displayName'] as String? ?? '',
      kind: json['kind'] as String? ?? 'NEW',
      roundNo: (json['roundNo'] as num?)?.toInt() ?? 1,
      status: json['status'] as String? ?? '',
      content: json['content'] as String? ?? '',
      staticStatus: json['staticStatus'] as String? ?? '',
      staticReport: json['staticReport'] as String? ?? '',
      aiReviewStatus: json['aiReviewStatus'] as String? ?? '',
      aiReviewReport: json['aiReviewReport'] as String? ?? '',
      testStatus: json['testStatus'] as String? ?? '',
      testReport: json['testReport'] as String? ?? '',
      paginationStatus: json['paginationStatus'] as String? ?? '',
      paginationReport: json['paginationReport'] as String? ?? '',
      qualityStatus: json['qualityStatus'] as String? ?? '',
      qualityReport: json['qualityReport'] as String? ?? '',
      createTime: json['createTime'] as String? ?? '',
    );
  }
}

/// 脚本源码历史快照。
class ScriptHistory {
  const ScriptHistory({
    required this.id,
    this.note = '',
    this.createTime = '',
    this.content = '',
  });

  final int id;
  final String note;
  final String createTime;
  final String content;

  factory ScriptHistory.fromJson(Map<String, dynamic> json) {
    return ScriptHistory(
      id: (json['id'] as num?)?.toInt() ?? 0,
      note: json['note'] as String? ?? '',
      createTime: json['createTime'] as String? ?? '',
      content: json['content'] as String? ?? '',
    );
  }
}

/// 当前生效脚本全文。
class ScriptContent {
  const ScriptContent({
    required this.name,
    required this.content,
    this.displayName = '',
    this.searchType = '',
    this.description = '',
    this.origin = 'classpath',
    this.location = '',
    this.shadowedBuiltin = false,
  });

  final String name;
  final String content;
  final String displayName;
  final String searchType;
  final String description;
  final String origin;
  final String location;
  final bool shadowedBuiltin;

  bool get builtin => origin == 'classpath';

  factory ScriptContent.fromJson(Map<String, dynamic> json) {
    return ScriptContent(
      name: json['name'] as String? ?? '',
      content: json['content'] as String? ?? '',
      displayName: json['displayName'] as String? ?? '',
      searchType: json['searchType'] as String? ?? '',
      description: json['description'] as String? ?? '',
      origin: json['origin'] as String? ?? 'classpath',
      location: json['location'] as String? ?? '',
      shadowedBuiltin: json['shadowedBuiltin'] as bool? ?? false,
    );
  }
}

/// 一个 LLM 角色配置。
class LlmRoleConfig {
  const LlmRoleConfig({
    required this.role,
    required this.roleText,
    this.baseUrl = '',
    this.model = '',
    this.temperature = 0.2,
    this.maxTokens = 4096,
    this.timeoutSeconds = 120,
    this.enabled = false,
    this.apiKeyMasked = '',
    this.source = '',
  });

  final String role;
  final String roleText;
  final String baseUrl;
  final String model;
  final double temperature;
  final int maxTokens;
  final int timeoutSeconds;
  final bool enabled;
  final String apiKeyMasked;
  final String source;

  bool get configured => enabled && baseUrl.isNotEmpty && model.isNotEmpty;

  String get sourceLabel => switch (source) {
    'DB' => '本地配置',
    'CONFIG' => '配置文件',
    'AI' => '默认值',
    _ => source,
  };

  factory LlmRoleConfig.fromJson(Map<String, dynamic> json) {
    return LlmRoleConfig(
      role: json['role'] as String? ?? '',
      roleText: json['roleText'] as String? ?? '',
      baseUrl: json['baseUrl'] as String? ?? '',
      model: json['model'] as String? ?? '',
      temperature: (json['temperature'] as num?)?.toDouble() ?? 0.2,
      maxTokens: (json['maxTokens'] as num?)?.toInt() ?? 4096,
      timeoutSeconds: (json['timeoutSeconds'] as num?)?.toInt() ?? 120,
      enabled: json['enabled'] as bool? ?? false,
      apiKeyMasked: json['apiKeyMasked'] as String? ?? '',
      source: json['source'] as String? ?? '',
    );
  }
}

/// 任务时间线：任务级结论 + 按轮分组的事件。
class StudioTimeline {
  const StudioTimeline({
    required this.taskId,
    required this.taskNo,
    required this.scriptName,
    required this.status,
    required this.stage,
    required this.roundNo,
    required this.conclusionCode,
    required this.conclusionText,
    required this.nextAction,
    required this.rounds,
    this.resumeNode = '',
    this.resumeNodeText = '',
    this.resumeRevisionId = 0,
    this.resumeRoundNo = 0,
  });

  final int taskId;
  final String taskNo;
  final String scriptName;
  final String status;
  final String stage;
  final int roundNo;
  final String conclusionCode;
  final String conclusionText;
  final String nextAction;
  final List<StudioTimelineRound> rounds;
  final String resumeNode;
  final String resumeNodeText;
  final int resumeRevisionId;
  final int resumeRoundNo;

  bool get running => status == 'QUEUED' || status == 'RUNNING';
  bool get warning => conclusionCode == 'READY_WITH_WARNING';
  bool get failed => conclusionCode == 'FAILED';
  bool get canResume => resumeNodeText.isNotEmpty;
  bool get resuming => running && canResume;

  factory StudioTimeline.fromJson(Map<String, dynamic> json) {
    return StudioTimeline(
      taskId: (json['taskId'] as num?)?.toInt() ?? 0,
      taskNo: json['taskNo'] as String? ?? '',
      scriptName: json['scriptName'] as String? ?? '',
      status: json['status'] as String? ?? '',
      stage: json['stage'] as String? ?? '',
      roundNo: (json['roundNo'] as num?)?.toInt() ?? 0,
      conclusionCode: json['conclusionCode'] as String? ?? '',
      conclusionText: json['conclusionText'] as String? ?? '',
      nextAction: json['nextAction'] as String? ?? '',
      rounds: (json['rounds'] as List<dynamic>? ?? <dynamic>[])
          .whereType<Map<String, dynamic>>()
          .map(StudioTimelineRound.fromJson)
          .toList(),
      resumeNode: json['resumeNode'] as String? ?? '',
      resumeNodeText: json['resumeNodeText'] as String? ?? '',
      resumeRevisionId: (json['resumeRevisionId'] as num?)?.toInt() ?? 0,
      resumeRoundNo: (json['resumeRoundNo'] as num?)?.toInt() ?? 0,
    );
  }
}

/// 时间线里的一轮。
class StudioTimelineRound {
  const StudioTimelineRound({
    required this.roundNo,
    required this.revisionId,
    required this.revisionStatus,
    required this.revisionStatusText,
    required this.paginationStatus,
    required this.conclusionText,
    required this.events,
  });

  final int roundNo;
  final int revisionId;
  final String revisionStatus;
  final String revisionStatusText;
  final String paginationStatus;
  final String conclusionText;
  final List<StudioTimelineEvent> events;

  factory StudioTimelineRound.fromJson(Map<String, dynamic> json) {
    return StudioTimelineRound(
      roundNo: (json['roundNo'] as num?)?.toInt() ?? 1,
      revisionId: (json['revisionId'] as num?)?.toInt() ?? 0,
      revisionStatus: json['revisionStatus'] as String? ?? '',
      revisionStatusText: json['revisionStatusText'] as String? ?? '',
      paginationStatus: json['paginationStatus'] as String? ?? '',
      conclusionText: json['conclusionText'] as String? ?? '',
      events: (json['events'] as List<dynamic>? ?? <dynamic>[])
          .whereType<Map<String, dynamic>>()
          .map(StudioTimelineEvent.fromJson)
          .toList(),
    );
  }
}

/// 时间线里的单个动作。
class StudioTimelineEvent {
  const StudioTimelineEvent({
    required this.id,
    required this.eventType,
    required this.eventTypeText,
    required this.status,
    required this.summary,
    required this.detailJson,
    required this.model,
    required this.durationMs,
    required this.createTime,
  });

  final int id;
  final String eventType;
  final String eventTypeText;
  final String status;
  final String summary;
  final String detailJson;
  final String model;
  final int durationMs;
  final String createTime;

  bool get running => status == 'RUNNING';
  bool get failed => status == 'FAIL' || status == 'UNSAFE' || status == 'LOW';
  bool get skipped => status == 'SKIPPED';
  bool get hasDetail => detailJson.trim().isNotEmpty;

  factory StudioTimelineEvent.fromJson(Map<String, dynamic> json) {
    return StudioTimelineEvent(
      id: (json['id'] as num?)?.toInt() ?? 0,
      eventType: json['eventType'] as String? ?? '',
      eventTypeText: json['eventTypeText'] as String? ?? '',
      status: json['status'] as String? ?? '',
      summary: json['summary'] as String? ?? '',
      detailJson: json['detailJson'] as String? ?? '',
      model: json['model'] as String? ?? '',
      durationMs: (json['durationMs'] as num?)?.toInt() ?? 0,
      createTime: json['createTime'] as String? ?? '',
    );
  }
}

/// 本地时间解析：后端返回 `yyyy-MM-dd HH:mm:ss`，也兼容 ISO 与纳秒级小数秒。
DateTime? parseStudioTime(String? raw) {
  if (raw == null || raw.trim().isEmpty) {
    return null;
  }
  var normalized = raw.trim().replaceFirst(' ', 'T');
  // Dart 的 DateTime 最多接受 6 位小数秒，后端 LocalDateTime 可能带 7 位。
  final dot = normalized.indexOf('.');
  if (dot >= 0) {
    var end = dot + 1;
    while (end < normalized.length && _isDigit(normalized.codeUnitAt(end))) {
      end++;
    }
    if (end - dot - 1 > 6) {
      normalized =
          '${normalized.substring(0, dot + 7)}${normalized.substring(end)}';
    }
  }
  return DateTime.tryParse(normalized);
}

bool _isDigit(int codeUnit) => codeUnit >= 48 && codeUnit <= 57;

String studioTimeLabel(String raw) {
  final parsed = parseStudioTime(raw);
  if (parsed == null) {
    return raw;
  }
  final local = parsed.toLocal();
  final month = local.month.toString().padLeft(2, '0');
  final day = local.day.toString().padLeft(2, '0');
  final hour = local.hour.toString().padLeft(2, '0');
  final minute = local.minute.toString().padLeft(2, '0');
  return '$month-$day $hour:$minute';
}
