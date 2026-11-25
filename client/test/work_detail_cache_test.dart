import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/features/catalog/data/work_detail_cache.dart';
import 'package:nexus_desktop/features/catalog/model/work_models.dart';
import 'package:path/path.dart' as p;

/// 详情快照：同一作品命中同一份缓存，过期和损坏都要安全退化为“没有缓存”。
void main() {
  late Directory root;
  late WorkDetailCacheStore store;

  setUp(() {
    root = Directory(
      p.join(
        Directory.current.path,
        '.dart_tool',
        'test-tmp',
        'work_detail_cache_${DateTime.now().microsecondsSinceEpoch}',
      ),
    );
    store = WorkDetailCacheStore(dataDir: root.path);
  });

  tearDown(() {
    if (root.existsSync()) {
      root.deleteSync(recursive: true);
    }
  });

  const data = <String, dynamic>{
    'summary': <String, dynamic>{
      'title': '葬送的芙莉莲',
      'detailUrl': 'https://example.test/work/1',
    },
    'units': <Map<String, dynamic>>[
      <String, dynamic>{'index': 1, 'title': '第 1 集'},
    ],
    'resources': <Map<String, dynamic>>[],
  };

  test('保存后能读回同一份详情，并带上保存时间', () async {
    await store.save(
      url: 'https://example.test/work/1',
      title: '葬送的芙莉莲',
      type: WorkType.anime,
      data: data,
    );

    final cached = await store.load(
      url: 'https://example.test/work/1',
      title: '葬送的芙莉莲',
      type: WorkType.anime,
    );

    expect(cached, isNotNull);
    final summary = cached!.data['summary'] as Map<String, dynamic>;
    expect(summary['title'], '葬送的芙莉莲');
    expect(cached.isStale, isFalse);
  });

  test('没有具体地址时用类型和标题定位同一作品', () async {
    await store.save(
      url: '',
      title: '同一部作品',
      type: WorkType.anime,
      data: data,
    );

    expect(
      await store.load(url: '', title: '同一部作品', type: WorkType.anime),
      isNotNull,
    );
    expect(
      await store.load(url: '', title: '另一部作品', type: WorkType.anime),
      isNull,
    );
  });

  test('两小时前的快照标记为可能过期，但仍可展示', () async {
    await store.save(
      url: 'https://example.test/work/1',
      title: '葬送的芙莉莲',
      type: WorkType.anime,
      data: data,
    );
    final file = File(
      store.pathFor(
        url: 'https://example.test/work/1',
        title: '葬送的芙莉莲',
        type: WorkType.anime,
      ),
    );
    final decoded = jsonDecode(await file.readAsString()) as Map<String, dynamic>;
    decoded['savedAt'] = DateTime.now()
        .subtract(const Duration(hours: 3))
        .toIso8601String();
    await file.writeAsString(jsonEncode(decoded));

    final cached = await store.load(
      url: 'https://example.test/work/1',
      title: '葬送的芙莉莲',
      type: WorkType.anime,
    );

    expect(cached, isNotNull);
    expect(cached!.isStale, isTrue);
  });

  test('超过七天的快照直接丢弃', () async {
    await store.save(
      url: 'https://example.test/work/1',
      title: '葬送的芙莉莲',
      type: WorkType.anime,
      data: data,
    );
    final file = File(
      store.pathFor(
        url: 'https://example.test/work/1',
        title: '葬送的芙莉莲',
        type: WorkType.anime,
      ),
    );
    final decoded = jsonDecode(await file.readAsString()) as Map<String, dynamic>;
    decoded['savedAt'] = DateTime.now()
        .subtract(const Duration(days: 8))
        .toIso8601String();
    await file.writeAsString(jsonEncode(decoded));

    expect(
      await store.load(
        url: 'https://example.test/work/1',
        title: '葬送的芙莉莲',
        type: WorkType.anime,
      ),
      isNull,
    );
  });

  test('损坏文件当作没有缓存，不抛异常', () async {
    final file = File(
      store.pathFor(
        url: 'https://example.test/work/1',
        title: '葬送的芙莉莲',
        type: WorkType.anime,
      ),
    );
    await file.parent.create(recursive: true);
    await file.writeAsString('{broken');

    expect(
      await store.load(
        url: 'https://example.test/work/1',
        title: '葬送的芙莉莲',
        type: WorkType.anime,
      ),
      isNull,
    );
  });
}
