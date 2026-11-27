import 'dart:async';

import 'package:flutter/foundation.dart';

import '../data/studio_repository.dart';
import '../model/studio_models.dart';

/// 接入方式：新站 / 修复现有源。
enum ComposeMode { create, fix }

/// 工坊分区加载阶段。
enum StudioPhase { idle, loading, ready, failed }

/// 脚本工坊状态。
///
/// 五个分区各自加载、各自报错，避免模型未配置时连脚本源列表都打不开。
class StudioController extends ChangeNotifier {
  StudioController({required this.repository});

  final StudioRepository repository;

  StudioSection _section = StudioSection.compose;
  StudioSection get section => _section;

  ComposeMode _composeMode = ComposeMode.create;
  ComposeMode get composeMode => _composeMode;

  String _fixSourceName = '';
  String get fixSourceName => _fixSourceName;

  ScriptDomain? _composeDomain;
  ScriptDomain? get composeDomain => _composeDomain;

  bool _disposed = false;

  // ---------- 脚本源 ----------

  List<StudioSource> _sources = const <StudioSource>[];
  List<StudioSource> get sources => _sources;

  StudioPhase _sourcePhase = StudioPhase.idle;
  StudioPhase get sourcePhase => _sourcePhase;
  String? _sourceError;
  String? get sourceError => _sourceError;

  ScriptDomain? _domainFilter;
  ScriptDomain? get domainFilter => _domainFilter;

  String _sourceStatusFilter = 'ALL';
  String get sourceStatusFilter => _sourceStatusFilter;

  List<StudioSource> get filteredSources {
    return _sources.where((source) {
      if (_domainFilter != null &&
          !_domainFilter!.contentTypes.contains(source.searchType)) {
        return false;
      }
      return switch (_sourceStatusFilter) {
        'ACTIVE' => source.active,
        'DISABLED' => !source.active,
        'ERROR' => !source.health.healthy,
        _ => true,
      };
    }).toList();
  }

  /// 各内容类型的可用源数量。
  int countForDomain(ScriptDomain domain) {
    return _sources
        .where(
          (source) =>
              source.active && domain.contentTypes.contains(source.searchType),
        )
        .length;
  }

  int get failingSourceCount => _sources
      .where((source) => source.active && !source.health.healthy)
      .length;

  // ---------- 任务 ----------

  List<StudioTask> _tasks = const <StudioTask>[];
  List<StudioTask> get tasks => _tasks;

  StudioPhase _taskPhase = StudioPhase.idle;
  StudioPhase get taskPhase => _taskPhase;
  String? _taskError;
  String? get taskError => _taskError;

  bool _taskLoadingMore = false;
  bool get taskLoadingMore => _taskLoadingMore;
  int _taskPage = 1;
  bool _taskHasNext = false;
  bool get taskHasNext => _taskHasNext;

  bool _submitting = false;
  bool get submitting => _submitting;

  Timer? _pollTimer;
  bool _polling = false;

  // ---------- 待启用 ----------

  List<StudioRevision> _revisions = const <StudioRevision>[];
  List<StudioRevision> get revisions => _revisions;

  List<StudioRevision> get pendingRevisions =>
      _revisions.where((revision) => revision.ready).toList();

  StudioPhase _revisionPhase = StudioPhase.idle;
  StudioPhase get revisionPhase => _revisionPhase;
  String? _revisionError;
  String? get revisionError => _revisionError;

  // ---------- 模型 ----------

  List<LlmRoleConfig> _llmConfigs = const <LlmRoleConfig>[];
  List<LlmRoleConfig> get llmConfigs => _llmConfigs;

  StudioPhase _llmPhase = StudioPhase.idle;
  StudioPhase get llmPhase => _llmPhase;
  String? _llmError;
  String? get llmError => _llmError;

  /// 生成、审核、质量三个角色都可用，才算 AI 能跑完整条流水线。
  bool get aiAvailable {
    const requiredRoles = <String>['doctor', 'reviewer', 'quality'];
    return requiredRoles.every(
      (role) =>
          _llmConfigs.any((config) => config.role == role && config.configured),
    );
  }

  // ---------- 凭据 ----------

  List<String> _credentialHosts = const <String>[];
  List<String> get credentialHosts => _credentialHosts;

  StudioPhase _credentialPhase = StudioPhase.idle;
  StudioPhase get credentialPhase => _credentialPhase;
  String? _credentialError;
  String? get credentialError => _credentialError;

  // ---------- 初始化与导航 ----------

  Future<void> initialize() async {
    await Future.wait(<Future<void>>[
      reloadSources(),
      reloadTasks(),
      reloadRevisions(),
      reloadLlmConfigs(),
      reloadCredentials(),
    ]);
  }

  void switchSection(StudioSection next) {
    if (_section == next) {
      return;
    }
    _section = next;
    _notify();
  }

  void selectDomain(ScriptDomain? domain) {
    _domainFilter = domain;
    _notify();
  }

  void setComposeMode(ComposeMode mode) {
    if (_composeMode == mode) {
      return;
    }
    _composeMode = mode;
    _notify();
  }

  void selectFixSource(String scriptName) {
    if (_fixSourceName == scriptName) {
      return;
    }
    _fixSourceName = scriptName;
    _notify();
  }

  /// 从脚本源或源码面板发起修复：切到接入区的修复模式并选中该源。
  void startFix(StudioSource source) {
    _composeMode = ComposeMode.fix;
    _fixSourceName = source.scriptName;
    _section = StudioSection.compose;
    _notify();
  }

  /// 点击一个还没有源的内容类型：直接去接入区，并带上类型提示。
  void startComposeForDomain(ScriptDomain domain) {
    _composeMode = ComposeMode.create;
    _composeDomain = domain;
    _section = StudioSection.compose;
    _notify();
  }

  void clearComposeDomain() {
    _composeDomain = null;
  }

  /// 从脚本源跳到来源列表并只看这个内容类型。
  void showSourcesOfDomain(ScriptDomain domain) {
    _domainFilter = domain;
    _section = StudioSection.sources;
    _notify();
  }

  void setSourceStatusFilter(String value) {
    if (_sourceStatusFilter == value) {
      return;
    }
    _sourceStatusFilter = value;
    _notify();
  }

  // ---------- 加载 ----------

  Future<void> reloadSources() async {
    _sourcePhase = StudioPhase.loading;
    _sourceError = null;
    _notify();
    try {
      _sources = await repository.listSources();
      _sourcePhase = StudioPhase.ready;
    } catch (error) {
      _sourcePhase = StudioPhase.failed;
      _sourceError = _messageOf(error);
    }
    _notify();
  }

  /// 读取单个源的完整健康详情（工坊浮层）。
  Future<StudioHealth> readSourceHealth(String scriptName) {
    return repository.readSourceHealth(scriptName);
  }

  /// 重置健康状态并同步更新列表行，避免用户还要手动刷新。
  Future<StudioHealth> resetSourceHealth(String scriptName) async {
    final health = await repository.resetSourceHealth(scriptName);
    _sources = _sources
        .map(
          (source) => source.scriptName == scriptName
              ? source.copyWith(health: health)
              : source,
        )
        .toList();
    _notify();
    return health;
  }

  Future<void> reloadTasks({bool silent = false}) async {
    if (!silent) {
      _taskPhase = StudioPhase.loading;
      _taskError = null;
      _notify();
    }
    try {
      final tasks = await repository.listTasks(pageSize: 20);
      final wasRunning = _tasks.any((task) => task.running);
      // 静默轮询只刷新第一页：用户已经「加载更多」时直接整体替换会把列表
      // 缩回 20 条并重置滚动位置。这里按 id 合并，保留已加载的更早任务。
      if (silent && _taskPage > 1) {
        final freshIds = tasks.map((task) => task.id).toSet();
        _tasks = <StudioTask>[
          ...tasks,
          ..._tasks.where((task) => !freshIds.contains(task.id)),
        ];
      } else {
        _tasks = tasks;
        _taskPage = 1;
        _taskHasNext = tasks.length >= 20;
      }
      _taskPhase = StudioPhase.ready;
      final nowRunning = tasks.any((task) => task.running);
      if (nowRunning) {
        _startPolling();
      } else {
        _stopPolling();
      }
      // 有任务刚结束：刷新待启用和脚本源，用户不用手动点刷新。
      if (wasRunning && !nowRunning) {
        unawaited(reloadRevisions(silent: true));
        unawaited(reloadSources());
      }
    } catch (error) {
      if (!silent) {
        _taskPhase = StudioPhase.failed;
        _taskError = _messageOf(error);
      } else {
        _taskError = _messageOf(error);
      }
    }
    _notify();
  }

  Future<void> loadMoreTasks() async {
    if (_taskLoadingMore || !_taskHasNext) {
      return;
    }
    _taskLoadingMore = true;
    _notify();
    try {
      final next = await repository.listTasks(
        current: _taskPage + 1,
        pageSize: 20,
      );
      _tasks = <StudioTask>[..._tasks, ...next];
      _taskPage += 1;
      _taskHasNext = next.length >= 20;
    } catch (error) {
      _taskError = _messageOf(error);
    } finally {
      _taskLoadingMore = false;
      _notify();
    }
  }

  Future<void> reloadRevisions({bool silent = false}) async {
    if (!silent) {
      _revisionPhase = StudioPhase.loading;
      _revisionError = null;
      _notify();
    }
    try {
      _revisions = await repository.listRevisions();
      _revisionPhase = StudioPhase.ready;
    } catch (error) {
      _revisionPhase = StudioPhase.failed;
      _revisionError = _messageOf(error);
    }
    _notify();
  }

  Future<void> reloadLlmConfigs() async {
    _llmPhase = StudioPhase.loading;
    _llmError = null;
    _notify();
    try {
      _llmConfigs = await repository.listLlmConfigs();
      _llmPhase = StudioPhase.ready;
    } catch (error) {
      _llmPhase = StudioPhase.failed;
      _llmError = _messageOf(error);
    }
    _notify();
  }

  Future<void> reloadCredentials() async {
    _credentialPhase = StudioPhase.loading;
    _credentialError = null;
    _notify();
    try {
      _credentialHosts = await repository.listCredentialHosts();
      _credentialPhase = StudioPhase.ready;
    } catch (error) {
      _credentialPhase = StudioPhase.failed;
      _credentialError = _messageOf(error);
    }
    _notify();
  }

  // ---------- 任务提交 ----------

  Future<StudioTask?> submitTask({
    required String kind,
    required String targetUrl,
    required String requirement,
    String sourceScriptName = '',
  }) async {
    if (_submitting) {
      return null;
    }
    _submitting = true;
    _taskError = null;
    _notify();
    try {
      final task = await repository.createTask(
        kind: kind,
        targetUrl: targetUrl,
        requirement: requirement,
        sourceScriptName: sourceScriptName,
      );
      _section = StudioSection.tasks;
      await reloadTasks(silent: true);
      return task;
    } catch (error) {
      _taskError = _messageOf(error);
      return null;
    } finally {
      _submitting = false;
      _notify();
    }
  }

  Future<void> cancelTask(StudioTask task) async {
    await repository.cancelTask(task.id);
    await reloadTasks(silent: true);
  }

  Future<void> retryTask(StudioTask task) async {
    await repository.retryTask(task.id);
    await reloadTasks(silent: true);
  }

  // ---------- 待启用 ----------

  Future<void> applyRevision(StudioRevision revision) async {
    await repository.applyRevision(revision.id);
    await Future.wait(<Future<void>>[
      reloadRevisions(silent: true),
      reloadSources(),
      reloadTasks(silent: true),
    ]);
  }

  Future<void> deleteRevision(StudioRevision revision) async {
    await repository.deleteRevision(revision.id);
    await reloadRevisions(silent: true);
  }

  // ---------- 脚本源 ----------

  Future<void> reloadScriptsNow() async {
    await repository.reloadScripts();
    await reloadSources();
  }

  Future<void> toggleSource(StudioSource source) async {
    final id = source.id;
    if (id == null) {
      throw StateError('内置源不能停用，只能修复或覆盖');
    }
    await repository.setSourceStatus(id, !source.active);
    await reloadSources();
  }

  Future<void> deleteSource(StudioSource source) async {
    final id = source.id;
    if (id == null) {
      throw StateError('内置源不能删除');
    }
    await repository.deleteSource(id);
    await reloadSources();
  }

  Future<void> saveSourceContent(int id, String content) async {
    await repository.writeScript(id, content);
    await reloadSources();
  }

  Future<void> rollbackSource(int id, int historyId) async {
    await repository.rollback(id, historyId);
    await reloadSources();
  }

  Future<ScriptContent> readScript(String name) => repository.readScript(name);

  /// 导入脚本并刷新列表；同名覆盖由页面先确认，再传 overwrite。
  Future<StudioSource> importScript(
    String content, {
    required bool overwrite,
  }) async {
    final source = await repository.importScript(
      content: content,
      overwrite: overwrite,
    );
    await reloadSources();
    return source;
  }

  /// 导出用：数据库源按 id 读，内置源按注册表名读。
  Future<String> readContentForSource(StudioSource source) async {
    final id = source.id;
    if (id != null) {
      return repository.readSourceContent(id);
    }
    final content = await repository.readScript(source.scriptName);
    return content.content;
  }

  /// 拉取任务时间线；任务详情打开时按需调用，不放进全局状态，避免列表刷新覆盖时间线。
  Future<StudioTimeline> loadTimeline(StudioTask task) =>
      repository.taskTimeline(task.id);

  Future<String> readSourceContent(int id) => repository.readSourceContent(id);

  Future<List<ScriptHistory>> listHistory(int id) => repository.listHistory(id);

  Future<ScriptHistory> readHistory(int id, int historyId) =>
      repository.readHistory(id, historyId);

  // ---------- 模型与凭据 ----------

  Future<void> saveLlmConfigs({
    required List<String> roles,
    required String baseUrl,
    required String model,
    required String apiKey,
    required double temperature,
    required int maxTokens,
    required int timeoutSeconds,
    required bool enabled,
  }) async {
    for (final role in roles) {
      await repository.saveLlmConfig(
        role: role,
        baseUrl: baseUrl,
        model: model,
        apiKey: apiKey,
        temperature: temperature,
        maxTokens: maxTokens,
        timeoutSeconds: timeoutSeconds,
        enabled: enabled,
      );
    }
    await reloadLlmConfigs();
  }

  Future<void> saveCredential({
    required String host,
    required String scriptName,
    required String credential,
  }) async {
    await repository.saveCredential(
      host: host,
      scriptName: scriptName,
      credential: credential,
    );
    await reloadCredentials();
  }

  Future<void> deleteCredential(String host) async {
    await repository.deleteCredential(host);
    await reloadCredentials();
  }

  // ---------- 轮询 ----------

  void _startPolling() {
    if (_polling || _disposed) {
      return;
    }
    _polling = true;
    _pollTimer = Timer.periodic(const Duration(seconds: 2), (_) {
      if (!_polling || _disposed) {
        return;
      }
      unawaited(reloadTasks(silent: true));
    });
  }

  void _stopPolling() {
    _polling = false;
    _pollTimer?.cancel();
    _pollTimer = null;
  }

  String _messageOf(Object error) {
    final text = error.toString();
    return text.isEmpty ? '加载失败，请稍后重试。' : text;
  }

  void _notify() {
    if (!_disposed) {
      notifyListeners();
    }
  }

  @override
  void dispose() {
    _disposed = true;
    _stopPolling();
    super.dispose();
  }
}
