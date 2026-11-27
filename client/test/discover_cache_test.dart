import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:atsume/features/discover/data/discover_cache.dart';
import 'package:path/path.dart' as p;

/// 发现页快照：原样存取后端响应，格式过旧或过期时要主动丢弃。
void main() {
  late Directory root;
  late DiscoverCacheStore store;

  setUp(() {
    root = Directory(
      p.join(
        Directory.current.path,
        '.dart_tool',
        'test-tmp',
        'discover_cache_${DateTime.now().microsecondsSinceEpoch}',
      ),
    );
    store = DiscoverCacheStore(dataDir: root.path);
  });

  tearDown(() {
    if (root.existsSync()) {
      root.deleteSync(recursive: true);
    }
  });

  const anime = <String, dynamic>{
    'updatedAt': '2026-11-25 08:00:00',
    'hot': <Map<String, dynamic>>[
      <String, dynamic>{
        'bangumiId': 1,
        'title': '进击的巨人',
        'detailUrl': 'https://bgm.tv/subject/1',
      },
    ],
    'week': <Map<String, dynamic>>[
      <String, dynamic>{
        'weekday': 2,
        'items': <Map<String, dynamic>>[
          <String, dynamic>{
            'bangumiId': 2,
            'title': '药屋少女的呢喃',
            'detailUrl': 'https://bgm.tv/subject/2',
          },
        ],
      },
    ],
  };

  test('番剧快照按原始 JSON 存读，放送表和热门都在', () async {
    await store.saveAnime(anime);
    final loaded = await store.loadAnime();

    expect(loaded, isNotNull);
    expect((loaded!['hot'] as List).length, 1);
    expect((loaded['week'] as List).length, 1);
  });

  test('影视与往季快照互不覆盖，往季按年份组合区分', () async {
    await store.saveDrama(<String, dynamic>{
      'items': <Map<String, dynamic>>[
        <String, dynamic>{'vodId': 9, 'title': '某个剧'},
      ],
    });
    await store.saveArchive(
      <int>{2024},
      <String, dynamic>{
        'items': <Map<String, dynamic>>[
          <String, dynamic>{'bangumiId': 3, 'title': '2024 的番'},
        ],
      },
    );

    expect(await store.loadDrama(), isNotNull);
    expect(await store.loadArchive(<int>{2024}), isNotNull);
    expect(await store.loadArchive(<int>{2023}), isNull);
    // 年份顺序不影响命中同一份缓存
    expect(await store.loadArchive(<int>{2024, 2023}), isNull);
  });

  test('格式版本不一致时丢弃旧文件', () async {
    final file = File(store.animePath());
    await file.parent.create(recursive: true);
    await file.writeAsString(
      jsonEncode(<String, Object?>{
        'version': 2,
        'savedAt': DateTime.now().toIso8601String(),
        'data': anime,
      }),
    );

    expect(await store.loadAnime(), isNull);
  });

  test('超过一周的快照不再使用', () async {
    await store.saveAnime(anime);
    final file = File(store.animePath());
    final decoded =
        jsonDecode(await file.readAsString()) as Map<String, dynamic>;
    decoded['savedAt'] = DateTime.now()
        .subtract(const Duration(days: 8))
        .toIso8601String();
    await file.writeAsString(jsonEncode(decoded));

    expect(await store.loadAnime(), isNull);
  });

  test('损坏的快照不会抛异常，只当作没有缓存', () async {
    final file = File(store.animePath());
    await file.parent.create(recursive: true);
    await file.writeAsString('{not json');

    expect(await store.loadAnime(), isNull);
  });

  test('旧版本热门快照会被删除，避免一直占空间', () async {
    final legacy = File(p.join(root.path, 'cache', 'discover-hot.json'));
    await legacy.parent.create(recursive: true);
    await legacy.writeAsString('{}');

    await store.removeLegacyHotSnapshot();

    expect(await legacy.exists(), isFalse);
  });
}
