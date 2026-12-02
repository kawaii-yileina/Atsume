import 'package:flutter_test/flutter_test.dart';
import 'package:atsume/features/studio/model/studio_models.dart';

/// 工坊模型的时间解析与健康字段映射。
void main() {
  test('纳秒级小数秒也能解析，不会因为 7 位小数导致时间为空', () {
    final parsed = parseStudioTime('2026-11-24T22:13:37.0192427');
    expect(parsed, isNotNull);
    expect(parsed!.year, 2026);
    expect(parsed.millisecond, 19);
  });

  test('健康列表行字段按后端契约映射', () {
    final source = StudioSource.fromHealthJson(<String, dynamic>{
      'name': 'healthprobe',
      'displayName': '健康探针',
      'searchType': 'drama',
      'healthStatus': 'UNAVAILABLE',
      'searchFailureCount': 3,
      'detailFailureCount': 0,
      'playbackFailureCount': 1,
      'lastFailureStage': 'PLAYBACK',
      'lastFailureKind': 'PARSE',
      'lastFailureReason': '没有解析到可播放地址',
      'lastFailureTime': '2026-11-24T22:13:37.0192427',
      'verificationPending': false,
    });

    expect(source.health.statusLabel, '本轮跳过');
    expect(source.health.searchFailureCount, 3);
    expect(source.health.playbackFailureCount, 1);
    expect(source.health.stageLabel, '播放解析');
    expect(source.health.kindLabel, '页面解析失败');
    expect(source.health.lastFailureTime, isNotNull);
    expect(source.failureCount, 3);
  });

  test('失败任务带续跑点：状态与提示都说清从哪个节点继续', () {
    final task = StudioTask.fromJson(<String, dynamic>{
      'id': 1,
      'taskNo': 'SD1',
      'status': 'FAILED',
      'roundNo': 4,
      'stage': 'FAILED',
      'resumeNode': 'AI_REVIEW',
      'resumeNodeText': '安全审核',
      'resumeRevisionId': 6,
    });

    expect(task.canResume, isTrue);
    expect(task.statusLabel, '失败·可续跑');
    expect(task.resumeHint, contains('安全审核'));
    expect(task.resumeHint, contains('不会重新生成'));
  });

  test('续跑中的任务：状态显示续跑中', () {
    final task = StudioTask.fromJson(<String, dynamic>{
      'id': 1,
      'taskNo': 'SD1',
      'status': 'RUNNING',
      'roundNo': 4,
      'stage': 'AI_REVIEW',
      'resumeNode': 'AI_REVIEW',
      'resumeNodeText': '安全审核',
      'resumeRevisionId': 6,
    });

    expect(task.resuming, isTrue);
    expect(task.statusLabel, '续跑中');
    expect(task.stageLabel, '正在安全审核');
  });

  test('时间线带续跑点：结论与续跑轮次按契约映射', () {
    final timeline = StudioTimeline.fromJson(<String, dynamic>{
      'taskId': 1,
      'taskNo': 'SD1',
      'status': 'FAILED',
      'stage': 'FAILED',
      'roundNo': 4,
      'conclusionCode': 'FAILED',
      'conclusionText': '失败，可从「安全审核」续跑',
      'nextAction': '点「续跑」会从「安全审核」继续，不会重新生成。',
      'rounds': <dynamic>[],
      'resumeNode': 'AI_REVIEW',
      'resumeNodeText': '安全审核',
      'resumeRevisionId': 6,
      'resumeRoundNo': 4,
    });

    expect(timeline.canResume, isTrue);
    expect(timeline.failed, isTrue);
    expect(timeline.resumeRoundNo, 4);
  });
}
