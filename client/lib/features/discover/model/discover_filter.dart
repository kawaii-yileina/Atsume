import 'discover_models.dart';

/// 发现页筛选的三组标签。
enum DiscoverTagGroup {
  genre('题材'),
  source('来源'),
  region('地区');

  const DiscoverTagGroup(this.label);

  final String label;
}

/// 发现页的筛选条件。
///
/// 三组之间取交集（题材、来源、地区都要满足），同一组里取并集
/// （选中任意一个标签就算符合）。这样既能表达“日本产的漫画改奇幻”，
/// 又不会因为同时选中两个题材而直接得到空结果。
///
/// 条件只在已经拿到的放送表和热门候选里过滤，不发网络请求。
class DiscoverFilter {
  const DiscoverFilter({
    this.genres = const <String>{},
    this.sources = const <String>{},
    this.regions = const <String>{},
  });

  final Set<String> genres;
  final Set<String> sources;
  final Set<String> regions;

  static const DiscoverFilter empty = DiscoverFilter();

  bool get isEmpty => genres.isEmpty && sources.isEmpty && regions.isEmpty;

  bool get isNotEmpty => !isEmpty;

  int get selectedCount => genres.length + sources.length + regions.length;

  Set<String> selectedOf(DiscoverTagGroup group) {
    switch (group) {
      case DiscoverTagGroup.genre:
        return genres;
      case DiscoverTagGroup.source:
        return sources;
      case DiscoverTagGroup.region:
        return regions;
    }
  }

  bool contains(DiscoverTagGroup group, String tag) =>
      selectedOf(group).contains(tag);

  DiscoverFilter toggled(DiscoverTagGroup group, String tag) {
    final next = <String>{...selectedOf(group)};
    if (!next.remove(tag)) {
      next.add(tag);
    }
    return _withGroup(group, next);
  }

  DiscoverFilter removed(DiscoverTagGroup group, String tag) {
    final next = <String>{...selectedOf(group)}..remove(tag);
    return _withGroup(group, next);
  }

  DiscoverFilter _withGroup(DiscoverTagGroup group, Set<String> values) {
    switch (group) {
      case DiscoverTagGroup.genre:
        return DiscoverFilter(
          genres: values,
          sources: sources,
          regions: regions,
        );
      case DiscoverTagGroup.source:
        return DiscoverFilter(
          genres: genres,
          sources: values,
          regions: regions,
        );
      case DiscoverTagGroup.region:
        return DiscoverFilter(
          genres: genres,
          sources: sources,
          regions: values,
        );
    }
  }

  /// 判断一部番是否满足当前条件。
  bool matches(DiscoverAnime anime) =>
      _passes(genres, anime.genres) &&
      _passes(sources, anime.sources) &&
      _passes(regions, anime.regions);

  static bool _passes(Set<String> selected, List<String> values) {
    if (selected.isEmpty) {
      return true;
    }
    return values.any(selected.contains);
  }
}
