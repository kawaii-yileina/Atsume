import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/features/discover/model/discover_filter.dart';
import 'package:nexus_desktop/features/discover/model/discover_models.dart';

/// 筛选条件的纯逻辑：同组并集、组间交集、可取消。
void main() {
  DiscoverAnime anime({
    List<String> genres = const <String>[],
    List<String> sources = const <String>[],
    List<String> regions = const <String>[],
  }) {
    return DiscoverAnime(
      bangumiId: 1,
      title: '测试番',
      genres: genres,
      sources: sources,
      regions: regions,
    );
  }

  test('没有条件时所有番都通过', () {
    expect(DiscoverFilter.empty.isEmpty, isTrue);
    expect(DiscoverFilter.empty.matches(anime()), isTrue);
  });

  test('同一组多选取并集', () {
    final filter = DiscoverFilter.empty
        .toggled(DiscoverTagGroup.genre, '奇幻')
        .toggled(DiscoverTagGroup.genre, '战斗');

    expect(filter.matches(anime(genres: <String>['奇幻'])), isTrue);
    expect(filter.matches(anime(genres: <String>['战斗'])), isTrue);
    expect(filter.matches(anime(genres: <String>['恋爱'])), isFalse);
  });

  test('不同组之间取交集', () {
    final filter = DiscoverFilter.empty
        .toggled(DiscoverTagGroup.genre, '奇幻')
        .toggled(DiscoverTagGroup.source, '漫画改');

    expect(
      filter.matches(anime(genres: <String>['奇幻'], sources: <String>['漫画改'])),
      isTrue,
    );
    expect(
      filter.matches(anime(genres: <String>['奇幻'], sources: <String>['原创'])),
      isFalse,
    );
  });

  test('再点一次可以取消，removed 只移除指定标签', () {
    final selected = DiscoverFilter.empty
        .toggled(DiscoverTagGroup.region, '日本')
        .toggled(DiscoverTagGroup.region, '中国');
    expect(selected.selectedCount, 2);

    final cancelled = selected.toggled(DiscoverTagGroup.region, '日本');
    expect(cancelled.regions, <String>{'中国'});

    final removed = selected.removed(DiscoverTagGroup.region, '中国');
    expect(removed.regions, <String>{'日本'});
    expect(removed.selectedCount, 1);
  });
}
