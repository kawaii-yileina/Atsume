import 'dart:io';
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:atsume/core/image/disk_image_cache.dart';
import 'package:atsume/core/image/atsume_image.dart';
import 'package:path/path.dart' as p;

/// 封面磁盘缓存：命中、过期、容量淘汰和清理都必须可预测。
void main() {
  late Directory root;

  setUp(() {
    root = Directory(
      p.join(
        Directory.current.path,
        '.dart_tool',
        'test-tmp',
        'disk_image_cache_${DateTime.now().microsecondsSinceEpoch}',
      ),
    );
  });

  tearDown(() {
    if (root.existsSync()) {
      root.deleteSync(recursive: true);
    }
  });

  DiskImageCache buildCache({
    int maxBytes = 512 * 1024 * 1024,
    DateTime Function()? clock,
  }) {
    return DiskImageCache(
      rootDir: root.path,
      maxBytes: maxBytes,
      clock: clock,
      onError: (message, error) {},
    );
  }

  test('写入后能按 URL 读回同一份字节', () async {
    final cache = buildCache();
    final bytes = Uint8List.fromList(<int>[1, 2, 3, 4, 5]);

    await cache.write('https://example.test/a.jpg', bytes);

    final loaded = await cache.read('https://example.test/a.jpg');
    expect(loaded, equals(bytes));
    expect(await cache.read('https://example.test/b.jpg'), isNull);
  });

  test('缓存文件名是哈希，不含原始 URL 中的特殊字符', () async {
    final cache = buildCache();
    final path = cache.pathForUrl('https://example.test/图 片.jpg?x=1');
    final name = p.basename(path);

    expect(name, isNot(contains('http')));
    expect(name, isNot(contains('?')));
    expect(name, isNot(contains(' ')));
    expect(name.endsWith('.jpg'), isTrue);
  });

  test('过期文件在读取时被删除，不会一直占空间', () async {
    var now = DateTime(2026, 11, 25, 12);
    final cache = buildCache(clock: () => now);
    final url = 'https://example.test/old.png';
    await cache.write(url, Uint8List.fromList(<int>[9, 9]));

    final file = File(cache.pathForUrl(url));
    await file.setLastModified(now.subtract(const Duration(days: 40)));
    now = now.add(const Duration(minutes: 1));

    expect(await cache.read(url), isNull);
    expect(await file.exists(), isFalse);
  });

  test('超出容量时从最久未访问的文件开始淘汰', () async {
    final filled = buildCache();
    final urls = <String>[
      'https://example.test/1.jpg',
      'https://example.test/2.jpg',
      'https://example.test/3.jpg',
    ];
    for (final url in urls) {
      await filled.write(url, Uint8List.fromList(List<int>.filled(100, 7)));
    }
    // 明确访问时间顺序：1 最旧，3 最新
    final base = DateTime(2026, 11, 25, 10);
    for (var index = 0; index < urls.length; index++) {
      await File(filled.pathForUrl(urls[index]))
          .setLastModified(base.add(Duration(minutes: index)));
    }

    final limited = buildCache(maxBytes: 250);
    await limited.prune();

    expect(await limited.read(urls[0]), isNull);
    expect(await limited.read(urls[1]), isNotNull);
    expect(await limited.read(urls[2]), isNotNull);
    expect(await limited.currentBytes(), lessThanOrEqualTo(250));
  });

  test('清空缓存后目录不再占用空间', () async {
    final cache = buildCache();
    await cache.write(
      'https://example.test/a.png',
      Uint8List.fromList(<int>[1]),
    );
    expect(await cache.currentBytes(), greaterThan(0));

    await cache.clear();

    expect(await cache.currentBytes(), 0);
  });

  test('空字节和空 URL 不写入缓存', () async {
    final cache = buildCache();

    await cache.write('https://example.test/empty.jpg', Uint8List(0));
    await cache.write('', Uint8List.fromList(<int>[1, 2]));

    expect(await cache.currentBytes(), 0);
  });

  test('图片 Provider 按 URL 与缩放比比较，避免重复解码', () {
    const first = AtsumeImageProvider('https://example.test/a.jpg');
    const second = AtsumeImageProvider('https://example.test/a.jpg');
    const other = AtsumeImageProvider('https://example.test/b.jpg');

    expect(first, equals(second));
    expect(first.hashCode, equals(second.hashCode));
    expect(first, isNot(equals(other)));
  });
}
