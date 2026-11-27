import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:atsume/design/theme.dart';
import 'package:atsume/design/tokens.dart';
import 'package:atsume/features/shared/site_top_bar.dart';
import 'package:atsume/features/studio/data/studio_repository.dart';
import 'package:atsume/features/studio/model/studio_models.dart';
import 'package:atsume/features/studio/studio_page.dart';

/// 测试用脚本工坊仓库：所有数据在内存里，便于验证交互而不是网络。
class FakeStudioRepository implements StudioRepository {
  FakeStudioRepository({
    this.sources = const <StudioSource>[],
    this.tasks = const <StudioTask>[],
    this.revisions = const <StudioRevision>[],
    this.llmConfigs = const <LlmRoleConfig>[],
    this.credentialHosts = const <String>[],
    this.histories = const <int, List<ScriptHistory>>{},
    this.contents = const <int, String>{},
    this.scriptContents = const <String, String>{},
    this.healths = const <String, StudioHealth>{},
  });

  List<StudioSource> sources;
  List<StudioTask> tasks;
  List<StudioRevision> revisions;
  List<LlmRoleConfig> llmConfigs;
  List<String> credentialHosts;
  Map<int, List<ScriptHistory>> histories;
  Map<int, String> contents;
  Map<String, String> scriptContents;
  Map<String, StudioHealth> healths;

  int createTaskCalls = 0;
  String lastCreateKind = '';
  String lastCreateUrl = '';
  String lastCreateRequirement = '';
  String lastCreateSourceName = '';

  final List<int> appliedRevisions = <int>[];
  final List<int> deletedRevisions = <int>[];
  final List<String> savedSourceContents = <String>[];
  final List<String> importedScripts = <String>[];
  final List<int> rolledBackHistories = <int>[];
  final List<String> savedLlmRoles = <String>[];
  final List<String> savedCredentialHosts = <String>[];
  final List<String> resetHealthScripts = <String>[];

  @override
  Future<List<StudioSource>> listSources() async => sources;

  @override
  Future<void> reloadScripts() async {}

  @override
  Future<ScriptContent> readScript(String name) async {
    return ScriptContent(
      name: name,
      content: scriptContents[name] ?? '// 内置脚本',
      origin: 'classpath',
    );
  }

  @override
  Future<StudioSource> importScript({
    required String content,
    required bool overwrite,
  }) async {
    importedScripts.add(content);
    return const StudioSource(
      scriptName: 'imported',
      displayName: '导入脚本',
      searchType: 'anime',
      id: 99,
      origin: 'db',
    );
  }

  @override
  Future<String> readSourceContent(int id) async => contents[id] ?? '// 数据库脚本';

  @override
  Future<void> writeScript(int id, String content) async {
    savedSourceContents.add(content);
    contents[id] = content;
  }

  @override
  Future<List<ScriptHistory>> listHistory(int id) async =>
      histories[id] ?? const <ScriptHistory>[];

  @override
  Future<ScriptHistory> readHistory(int id, int historyId) async {
    return (histories[id] ?? const <ScriptHistory>[]).firstWhere(
      (item) => item.id == historyId,
    );
  }

  @override
  Future<void> rollback(int id, int historyId) async {
    rolledBackHistories.add(historyId);
  }

  @override
  Future<void> setSourceStatus(int id, bool active) async {}

  @override
  Future<void> deleteSource(int id) async {}

  @override
  Future<StudioHealth> readSourceHealth(String name) async {
    final stored = healths[name];
    if (stored != null) {
      return stored;
    }
    final source = sources.firstWhere(
      (item) => item.scriptName == name,
      orElse: () =>
          StudioSource(scriptName: name, displayName: name, searchType: ''),
    );
    return source.health;
  }

  @override
  Future<StudioHealth> resetSourceHealth(String name) async {
    resetHealthScripts.add(name);
    final health = StudioHealth(scriptName: name);
    healths = <String, StudioHealth>{...healths, name: health};
    return health;
  }

  @override
  Future<List<StudioTask>> listTasks({
    int current = 1,
    int pageSize = 20,
  }) async => tasks;

  @override
  Future<StudioTask> createTask({
    required String kind,
    required String targetUrl,
    required String requirement,
    String sourceScriptName = '',
  }) async {
    createTaskCalls++;
    lastCreateKind = kind;
    lastCreateUrl = targetUrl;
    lastCreateRequirement = requirement;
    lastCreateSourceName = sourceScriptName;
    final task = StudioTask(
      id: createTaskCalls,
      taskNo: 'S-TEST-$createTaskCalls',
      kind: kind,
      targetUrl: targetUrl,
      status: 'QUEUED',
      sourceScriptName: sourceScriptName,
      createTime: '2026-11-21 20:00:00',
    );
    tasks = <StudioTask>[task, ...tasks];
    return task;
  }

  @override
  Future<void> cancelTask(int id) async {}

  @override
  Future<StudioTimeline> taskTimeline(int taskId) async {
    return StudioTimeline(
      taskId: taskId,
      taskNo: 'SD-$taskId',
      scriptName: 'demo',
      status: 'SUCCEEDED',
      stage: 'SUCCEEDED',
      roundNo: 1,
      conclusionCode: 'READY',
      conclusionText: '可以启用',
      nextAction: '点「启用」即可生效。',
      rounds: const <StudioTimelineRound>[],
    );
  }

  @override
  Future<void> retryTask(int id) async {}

  @override
  Future<List<StudioRevision>> listRevisions({
    int current = 1,
    int pageSize = 50,
  }) async => revisions;

  @override
  Future<void> applyRevision(int id) async {
    appliedRevisions.add(id);
  }

  @override
  Future<void> deleteRevision(int id) async {
    deletedRevisions.add(id);
  }

  @override
  Future<List<LlmRoleConfig>> listLlmConfigs() async => llmConfigs;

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
    savedLlmRoles.add(role);
  }

  @override
  Future<List<String>> listCredentialHosts() async => credentialHosts;

  @override
  Future<void> saveCredential({
    required String host,
    required String scriptName,
    required String credential,
  }) async {
    savedCredentialHosts.add(host);
    credentialHosts = <String>[host, ...credentialHosts];
  }

  @override
  Future<void> deleteCredential(String host) async {
    credentialHosts = credentialHosts.where((item) => item != host).toList();
  }
}

List<LlmRoleConfig> _configuredRoles() {
  const roles = <(String, String)>[
    ('agent', 'AI 助手对话'),
    ('doctor', '脚本生成/修订'),
    ('reviewer', '独立安全审核'),
    ('quality', '质量/相关性评估'),
    ('reranker', '网页搜索结果排序'),
  ];
  return <LlmRoleConfig>[
    for (final role in roles)
      LlmRoleConfig(
        role: role.$1,
        roleText: role.$2,
        baseUrl: 'https://example.test/v1',
        model: 'test-model',
        enabled: true,
        apiKeyMasked: '****abcd',
        source: 'DB',
      ),
  ];
}

const _builtinSource = StudioSource(
  scriptName: 'age',
  displayName: 'AGE动漫',
  searchType: 'anime',
  origin: 'classpath',
  location: 'classpath:scripts/age.js',
);

const _dbSource = StudioSource(
  id: 7,
  scriptName: 'mycomic',
  displayName: '我的漫画源',
  searchType: 'comic',
  origin: 'db',
  location: 'db:script_source/7',
  status: 'ACTIVE',
  health: StudioHealth(
    scriptName: 'mycomic',
    status: 'WATCH',
    searchFailureCount: 1,
  ),
);

Future<void> _pumpStudio(
  WidgetTester tester,
  FakeStudioRepository repository,
) async {
  tester.view.physicalSize = const Size(1500, 1100);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);

  await tester.pumpWidget(
    ProviderScope(
      overrides: [studioRepositoryProvider.overrideWithValue(repository)],
      child: MaterialApp(
        theme: buildAtsumeTheme(AtsumePalette.light),
        home: StudioPage(onNavigate: (SiteSection section) {}),
      ),
    ),
  );
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('模型未配置时提示原因并禁用提交', (tester) async {
    final repository = FakeStudioRepository(
      llmConfigs: <LlmRoleConfig>[
        const LlmRoleConfig(role: 'doctor', roleText: '脚本生成/修订'),
      ],
    );
    await _pumpStudio(tester, repository);

    expect(find.text('AI 还没有可用模型'), findsOneWidget);
    final button = tester.widget<FilledButton>(
      find.widgetWithText(FilledButton, '让 AI 写脚本'),
    );
    expect(button.onPressed, isNull);
  });

  testWidgets('任务详情展示时间线结论与下一步', (tester) async {
    final repository = FakeStudioRepository(
      llmConfigs: _configuredRoles(),
      tasks: const <StudioTask>[
        StudioTask(
          id: 3,
          taskNo: 'SD3',
          kind: 'FIX',
          targetUrl: 'https://example.test',
          status: 'SUCCEEDED',
          sourceScriptName: 'demo',
          stage: 'SUCCEEDED',
          roundNo: 1,
        ),
      ],
    );
    await _pumpStudio(tester, repository);

    await tester.tap(find.text('任务').first);
    await tester.pumpAndSettle();
    await tester.tap(find.text('demo'));
    await tester.pumpAndSettle();

    expect(find.text('可以启用'), findsOneWidget);
    expect(find.textContaining('点「启用」即可生效'), findsOneWidget);
  });

  testWidgets('接入新站会提交任务并切到任务分区', (tester) async {
    final repository = FakeStudioRepository(llmConfigs: _configuredRoles());
    await _pumpStudio(tester, repository);

    await tester.enterText(find.byType(TextField).at(0), '按角色名搜索图集');
    await tester.enterText(
      find.byType(TextField).at(1),
      'https://example.test',
    );
    await tester.tap(find.text('图集').last);
    await tester.tap(find.text('让 AI 写脚本'));
    await tester.pumpAndSettle();

    expect(repository.createTaskCalls, 1);
    expect(repository.lastCreateKind, 'NEW');
    expect(repository.lastCreateUrl, 'https://example.test');
    expect(repository.lastCreateRequirement, contains('内容类型：图集'));
    expect(find.text('任务'), findsWidgets);
  });

  testWidgets('修复模式选中源后提交 FIX 并沿用脚本名', (tester) async {
    final repository = FakeStudioRepository(
      llmConfigs: _configuredRoles(),
      sources: const <StudioSource>[_builtinSource],
    );
    await _pumpStudio(tester, repository);

    await tester.tap(find.text('修复现有源'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('选择一个要修复的源'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('AGE动漫').last);
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField).at(0), '搜索没有结果了');
    await tester.tap(find.text('让 AI 修复这个源'));
    await tester.pumpAndSettle();

    expect(repository.createTaskCalls, 1);
    expect(repository.lastCreateKind, 'FIX');
    expect(repository.lastCreateSourceName, 'age');
    expect(repository.lastCreateUrl, '');
  });

  testWidgets('内置源只读，数据库源可以保存源码', (tester) async {
    final repository = FakeStudioRepository(
      llmConfigs: _configuredRoles(),
      sources: const <StudioSource>[_builtinSource, _dbSource],
    );
    await _pumpStudio(tester, repository);
    await tester.tap(find.text('脚本源'));
    await tester.pumpAndSettle();

    expect(find.text('内置'), findsOneWidget);
    expect(find.text('我的'), findsWidgets);
    expect(find.text('最近失败'), findsOneWidget);

    await tester.tap(find.text('查看源码').first);
    await tester.pumpAndSettle();
    expect(find.text('内置脚本只读'), findsOneWidget);
    expect(find.text('保存并生效'), findsNothing);
    await tester.tap(find.byTooltip('关闭'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('查看源码').last);
    await tester.pumpAndSettle();
    expect(find.text('保存并生效'), findsOneWidget);
    await tester.tap(find.byTooltip('关闭'));
    await tester.pumpAndSettle();
  });

  testWidgets('源码历史可以预览并回退', (tester) async {
    final repository = FakeStudioRepository(
      llmConfigs: _configuredRoles(),
      sources: const <StudioSource>[_dbSource],
      contents: <int, String>{7: '// 当前内容'},
      histories: <int, List<ScriptHistory>>{
        7: <ScriptHistory>[
          const ScriptHistory(
            id: 41,
            note: '手动编辑前',
            createTime: '2026-11-20 18:30:00',
            content: '// 旧内容',
          ),
        ],
      },
    );
    await _pumpStudio(tester, repository);
    await tester.tap(find.text('脚本源'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('查看源码').first);
    await tester.pumpAndSettle();

    await tester.tap(find.text('手动编辑前'));
    await tester.pumpAndSettle();
    expect(find.text('退出预览'), findsOneWidget);

    await tester.tap(find.text('恢复此版本'));
    await tester.pumpAndSettle();
    expect(find.text('恢复到这个版本？'), findsOneWidget);
    await tester.tap(find.text('恢复并生效'));
    await tester.pumpAndSettle();

    expect(repository.rolledBackHistories, <int>[41]);
  });

  testWidgets('健康浮层展示三阶段与失败原因，并支持重置', (tester) async {
    final now = DateTime.now();
    final health = StudioHealth(
      scriptName: 'mycomic',
      status: 'WATCH',
      searchFailureCount: 2,
      detailFailureCount: 1,
      lastSuccessTime: now.subtract(const Duration(hours: 2)),
      lastFailureTime: now.subtract(const Duration(minutes: 5)),
      lastFailureStage: 'SEARCH',
      lastFailureKind: 'NETWORK',
      lastFailureReason: '连接超时（已脱敏）',
    );
    final repository = FakeStudioRepository(
      llmConfigs: _configuredRoles(),
      healths: <String, StudioHealth>{'mycomic': health},
      sources: <StudioSource>[
        StudioSource(
          id: 7,
          scriptName: 'mycomic',
          displayName: '我的漫画源',
          searchType: 'comic',
          origin: 'db',
          location: 'db:script_source/7',
          status: 'ACTIVE',
          health: health,
        ),
      ],
    );
    await _pumpStudio(tester, repository);
    await tester.tap(find.text('脚本源'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('最近失败'));
    await tester.pumpAndSettle();

    expect(find.text('连续失败 2 次'), findsOneWidget);
    expect(find.textContaining('网络或代理不可用'), findsOneWidget);
    expect(find.text('连接超时（已脱敏）'), findsOneWidget);

    await tester.tap(find.text('重置健康状态'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('重置'));
    await tester.pumpAndSettle();

    expect(repository.resetHealthScripts, <String>['mycomic']);
    expect(find.text('正常'), findsWidgets);
  });
}
