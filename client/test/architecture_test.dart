import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:path/path.dart' as p;

void main() {
  test('只有 core/player 可以直接依赖 media_kit', () {
    final allowedRoot = p
        .normalize(Directory('lib/core/player').absolute.path)
        .toLowerCase();
    final offenders = <String>[];

    for (final entity in Directory('lib').listSync(recursive: true)) {
      if (entity is! File || !entity.path.endsWith('.dart')) {
        continue;
      }
      final content = entity.readAsStringSync();
      if (!content.contains('package:media_kit')) {
        continue;
      }
      final absolute = p.normalize(entity.absolute.path).toLowerCase();
      if (!p.isWithin(allowedRoot, absolute)) {
        offenders.add(entity.path);
      }
    }

    expect(
      offenders,
      isEmpty,
      reason:
          '换 libmpv / 渲染管线时不能牵动页面，播放能力必须走 PlayerEngine。'
          '违规文件：${offenders.join(', ')}',
    );
  });
}
