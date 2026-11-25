import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/features/studio/model/studio_models.dart';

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
}
