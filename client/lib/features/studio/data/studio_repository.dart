import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/backend/backend_controller.dart';
import '../../../core/backend/local_api_client.dart';
import '../model/studio_models.dart';

/// 脚本工坊接口。
///
/// 工坊要同时看注册表（内置 + 数据库）和数据库管理态，所以列表接口做了合并；
/// 页面不需要知道某个源是随包内置还是自己接的。
abstract interface class StudioRepository {
  Future<List<StudioSource>> listSources();

  Future<void> reloadScripts();

  Future<ScriptContent> readScript(String name);

  /// 导入外部脚本；同名覆盖由调用方确认后传 overwrite=true。
  Future<StudioSource> importScript({
    required String content,
    required bool overwrite,
  });

  Future<String> readSourceContent(int id);

  Future<void> writeScript(int id, String content);

  Future<List<ScriptHistory>> listHistory(int id);

  Future<ScriptHistory> readHistory(int id, int historyId);

  Future<void> rollback(int id, int historyId);

  Future<void> setSourceStatus(int id, bool active);

  Future<void> deleteSource(int id);

  /// 单个脚本的健康详情（工坊浮层）。
  Future<StudioHealth> readSourceHealth(String name);

  /// 手动重置健康状态，让修好的源立刻恢复。
  Future<StudioHealth> resetSourceHealth(String name);

  Future<List<StudioTask>> listTasks({int current = 1, int pageSize = 20});

  /// 任务时间线：按轮分组的事件、当前动作与结论
  Future<StudioTimeline> taskTimeline(int taskId);

  Future<StudioTask> createTask({
    required String kind,
    required String targetUrl,
    required String requirement,
    String sourceScriptName = '',
  });

  Future<void> cancelTask(int id);

  Future<void> retryTask(int id);

  Future<List<StudioRevision>> listRevisions({
    int current = 1,
    int pageSize = 50,
  });

  Future<void> applyRevision(int id);

  Future<void> deleteRevision(int id);

  Future<List<LlmRoleConfig>> listLlmConfigs();

  Future<void> saveLlmConfig({
    required String role,
    required String baseUrl,
    required String model,
    required String apiKey,
    required double temperature,
    required int maxTokens,
    required int timeoutSeconds,
    required bool enabled,
  });

  Future<List<String>> listCredentialHosts();

  Future<void> saveCredential({
    required String host,
    required String scriptName,
    required String credential,
  });

  Future<void> deleteCredential(String host);
}

final Provider<StudioRepository> studioRepositoryProvider =
    Provider<StudioRepository>(
      (ref) => HttpStudioRepository(client: ref.watch(localApiClientProvider)),
    );

class HttpStudioRepository implements StudioRepository {
  HttpStudioRepository({required this.client});

  final LocalApiClient client;

  @override
  Future<List<StudioSource>> listSources() async {
    final healthRaw = await client.request(
      'GET',
      '/script/health',
      timeout: const Duration(seconds: 20),
    );
    final healthMap = healthRaw is Map<String, dynamic>
        ? healthRaw
        : <String, dynamic>{};
    final sources = <String, StudioSource>{};
    for (final row in (healthMap['scripts'] as List<dynamic>? ?? <dynamic>[])) {
      if (row is Map<String, dynamic>) {
        final source = StudioSource.fromHealthJson(row);
        if (source.scriptName.isNotEmpty) {
          sources[source.scriptName] = source;
        }
      }
    }

    // 数据库源补充 id、状态和站点地址；已停用的源不在注册表里，也要列出来。
    var current = 1;
    while (true) {
      final pageRaw = await client.request(
        'GET',
        '/admin/script/sources',
        query: <String, String>{'current': '$current', 'pageSize': '50'},
        timeout: const Duration(seconds: 20),
      );
      final page = pageRaw is Map<String, dynamic>
          ? pageRaw
          : <String, dynamic>{};
      final records = (page['records'] as List<dynamic>? ?? <dynamic>[])
          .whereType<Map<String, dynamic>>()
          .toList();
      for (final record in records) {
        final name = record['scriptName'] as String? ?? '';
        if (name.isEmpty) {
          continue;
        }
        final existing = sources[name];
        if (existing != null && record['status'] == 'DISABLED') {
          // 注册表里还有同名内置版本可用：此时停用的是数据库覆盖层，不应该把运行中的内置源标成停用。
          continue;
        }
        sources[name] = existing == null
            ? StudioSource.fromDatabaseJson(record)
            : existing.mergeDatabase(record);
      }
      final total = (page['total'] as num?)?.toInt() ?? 0;
      if (records.isEmpty || current * 50 >= total) {
        break;
      }
      current++;
    }

    final list = sources.values.toList()
      ..sort((a, b) {
        final typeCompare = a.searchType.compareTo(b.searchType);
        if (typeCompare != 0) {
          return typeCompare;
        }
        return a.displayName.compareTo(b.displayName);
      });
    return list;
  }

  @override
  Future<void> reloadScripts() async {
    await client.request(
      'POST',
      '/script/reload',
      timeout: const Duration(seconds: 60),
    );
  }

  @override
  Future<ScriptContent> readScript(String name) async {
    final data = await client.request(
      'GET',
      '/script/content',
      query: <String, String>{'name': name},
      timeout: const Duration(seconds: 20),
    );
    return ScriptContent.fromJson(
      data is Map<String, dynamic> ? data : <String, dynamic>{},
    );
  }

  @override
  Future<StudioSource> importScript({
    required String content,
    required bool overwrite,
  }) async {
    final data = await client.request(
      'POST',
      '/script/sources/import',
      body: <String, Object>{'content': content, 'overwrite': overwrite},
      timeout: const Duration(seconds: 60),
    );
    final map = data is Map<String, dynamic> ? data : <String, dynamic>{};
    return StudioSource.fromDatabaseJson(map);
  }

  @override
  Future<String> readSourceContent(int id) async {
    final data = await client.request(
      'GET',
      '/script/sources/$id/content',
      timeout: const Duration(seconds: 20),
    );
    final map = data is Map<String, dynamic> ? data : <String, dynamic>{};
    return map['content'] as String? ?? '';
  }

  @override
  Future<void> writeScript(int id, String content) async {
    await client.request(
      'PUT',
      '/script/sources/$id/content',
      body: <String, Object>{'content': content},
      timeout: const Duration(seconds: 60),
    );
  }

  @override
  Future<List<ScriptHistory>> listHistory(int id) async {
    final data = await client.request(
      'GET',
      '/script/sources/$id/history',
      query: <String, String>{'limit': '20'},
      timeout: const Duration(seconds: 20),
    );
    return (data as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(ScriptHistory.fromJson)
        .toList();
  }

  @override
  Future<ScriptHistory> readHistory(int id, int historyId) async {
    final data = await client.request(
      'GET',
      '/script/sources/$id/history/$historyId',
      timeout: const Duration(seconds: 20),
    );
    return ScriptHistory.fromJson(
      data is Map<String, dynamic> ? data : <String, dynamic>{},
    );
  }

  @override
  Future<void> rollback(int id, int historyId) async {
    await client.request(
      'POST',
      '/script/sources/$id/rollback',
      query: <String, String>{'historyId': '$historyId'},
      timeout: const Duration(seconds: 60),
    );
  }

  @override
  Future<void> setSourceStatus(int id, bool active) async {
    await client.request(
      'PUT',
      '/script/sources/$id/status',
      body: <String, Object>{'status': active ? 'ACTIVE' : 'DISABLED'},
      timeout: const Duration(seconds: 30),
    );
  }

  @override
  Future<void> deleteSource(int id) async {
    await client.request(
      'DELETE',
      '/script/sources/$id',
      timeout: const Duration(seconds: 30),
    );
  }

  @override
  Future<StudioHealth> readSourceHealth(String name) async {
    final encoded = Uri.encodeComponent(name);
    final data = await client.request(
      'GET',
      '/script/health/$encoded',
      timeout: const Duration(seconds: 20),
    );
    return StudioHealth.fromJson(
      data is Map<String, dynamic> ? data : <String, dynamic>{},
    );
  }

  @override
  Future<StudioHealth> resetSourceHealth(String name) async {
    final encoded = Uri.encodeComponent(name);
    final data = await client.request(
      'POST',
      '/script/health/$encoded/reset',
      timeout: const Duration(seconds: 30),
    );
    return StudioHealth.fromJson(
      data is Map<String, dynamic> ? data : <String, dynamic>{},
    );
  }

  @override
  Future<List<StudioTask>> listTasks({
    int current = 1,
    int pageSize = 20,
  }) async {
    final data = await client.request(
      'GET',
      '/script/dev/tasks',
      query: <String, String>{'current': '$current', 'pageSize': '$pageSize'},
      timeout: const Duration(seconds: 20),
    );
    final page = data is Map<String, dynamic> ? data : <String, dynamic>{};
    return (page['records'] as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(StudioTask.fromJson)
        .toList();
  }

  @override
  Future<StudioTimeline> taskTimeline(int taskId) async {
    final data = await client.request(
      'GET',
      '/script/dev/tasks/$taskId/timeline',
      timeout: const Duration(seconds: 20),
    );
    final map = data is Map<String, dynamic> ? data : <String, dynamic>{};
    return StudioTimeline.fromJson(map);
  }

  @override
  Future<StudioTask> createTask({
    required String kind,
    required String targetUrl,
    required String requirement,
    String sourceScriptName = '',
  }) async {
    final data = await client.request(
      'POST',
      '/script/dev/tasks',
      body: <String, Object>{
        'kind': kind,
        'targetUrl': targetUrl,
        'requirement': requirement,
        'sourceScriptName': sourceScriptName,
      },
      timeout: const Duration(seconds: 30),
    );
    return StudioTask.fromJson(
      data is Map<String, dynamic> ? data : <String, dynamic>{},
    );
  }

  @override
  Future<void> cancelTask(int id) async {
    await client.request(
      'POST',
      '/script/dev/tasks/$id/cancel',
      timeout: const Duration(seconds: 30),
    );
  }

  @override
  Future<void> retryTask(int id) async {
    await client.request(
      'POST',
      '/script/dev/tasks/$id/retry',
      timeout: const Duration(seconds: 30),
    );
  }

  @override
  Future<List<StudioRevision>> listRevisions({
    int current = 1,
    int pageSize = 50,
  }) async {
    final data = await client.request(
      'GET',
      '/script/revisions',
      query: <String, String>{'current': '$current', 'pageSize': '$pageSize'},
      timeout: const Duration(seconds: 30),
    );
    final page = data is Map<String, dynamic> ? data : <String, dynamic>{};
    return (page['records'] as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(StudioRevision.fromJson)
        .toList();
  }

  @override
  Future<void> applyRevision(int id) async {
    await client.request(
      'POST',
      '/script/revisions/$id/apply',
      timeout: const Duration(seconds: 60),
    );
  }

  @override
  Future<void> deleteRevision(int id) async {
    await client.request(
      'DELETE',
      '/script/revisions/$id',
      timeout: const Duration(seconds: 30),
    );
  }

  @override
  Future<List<LlmRoleConfig>> listLlmConfigs() async {
    final data = await client.request(
      'GET',
      '/admin/llm/configs',
      timeout: const Duration(seconds: 20),
    );
    return (data as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(LlmRoleConfig.fromJson)
        .toList();
  }

  @override
  Future<void> saveLlmConfig({
    required String role,
    required String baseUrl,
    required String model,
    required String apiKey,
    required double temperature,
    required int maxTokens,
    required int timeoutSeconds,
    required bool enabled,
  }) async {
    await client.request(
      'PUT',
      '/admin/llm/configs/$role',
      body: <String, Object>{
        'baseUrl': baseUrl,
        'model': model,
        'apiKey': apiKey,
        'temperature': temperature,
        'maxTokens': maxTokens,
        'timeoutSeconds': timeoutSeconds,
        'enabled': enabled,
      },
      timeout: const Duration(seconds: 30),
    );
  }

  @override
  Future<List<String>> listCredentialHosts() async {
    final data = await client.request(
      'GET',
      '/script/credentials',
      timeout: const Duration(seconds: 20),
    );
    return (data as List<dynamic>? ?? <dynamic>[])
        .map((item) => item.toString())
        .where((item) => item.isNotEmpty)
        .toList();
  }

  @override
  Future<void> saveCredential({
    required String host,
    required String scriptName,
    required String credential,
  }) async {
    await client.request(
      'PUT',
      '/script/credentials',
      body: <String, Object>{
        'host': host,
        'scriptName': scriptName,
        'credential': credential,
      },
      timeout: const Duration(seconds: 30),
    );
  }

  @override
  Future<void> deleteCredential(String host) async {
    await client.request(
      'DELETE',
      '/script/credentials',
      query: <String, String>{'host': host},
      timeout: const Duration(seconds: 30),
    );
  }
}
