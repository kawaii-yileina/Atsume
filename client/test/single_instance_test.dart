import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/instance/single_instance.dart';
import 'package:path/path.dart' as p;

/// 单实例守卫：第二个进程退出并把已有窗口叫到前面。
void main() {
  late Directory root;
  late String dataDir;

  setUp(() {
    root = Directory(
      p.join(
        Directory.current.path,
        '.dart_tool',
        'test-tmp',
        'single_instance_${DateTime.now().microsecondsSinceEpoch}',
      ),
    );
    dataDir = p.join(root.path, 'nexus-data');
  });

  tearDown(() {
    if (root.existsSync()) {
      root.deleteSync(recursive: true);
    }
  });

  test('第一个实例拿到所有权，第二个实例被拒绝并触发聚焦', () async {
    var activated = 0;
    final first = await SingleInstanceGuard.acquire(
      dataDir: dataDir,
      onActivate: () async => activated++,
    );
    expect(first, isNotNull);

    final second = await SingleInstanceGuard.acquire(
      dataDir: dataDir,
      onActivate: () async => activated++,
    );
    expect(second, isNull);

    // 控制消息是异步处理的，留出一次事件循环的时间。
    await Future<void>.delayed(const Duration(milliseconds: 400));
    expect(activated, 1);

    await first!.dispose();
    expect(File(p.join(dataDir, 'runtime.json')).existsSync(), isFalse);

    // 释放后新实例可以重新拿到所有权。
    final third = await SingleInstanceGuard.acquire(
      dataDir: dataDir,
      onActivate: () async {},
    );
    expect(third, isNotNull);
    await third!.dispose();
  });
}
