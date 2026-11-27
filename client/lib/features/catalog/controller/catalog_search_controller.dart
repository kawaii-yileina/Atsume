import 'dart:async';

import 'package:flutter/foundation.dart';

import '../data/catalog_repository.dart';
import '../model/work_models.dart';

enum SearchPhase { idle, loading, ready, empty, failed }

/// 索引页状态。
///
/// 只依赖 [CatalogRepository]，不直接发 HTTP，也不碰 UI。
class CatalogSearchController extends ChangeNotifier {
  CatalogSearchController({required this.repository});

  final CatalogRepository repository;

  static const int pageSize = 20;

  WorkType _type = WorkType.anime;
  String _keyword = '';

  /// 当前标签搜索的标签；为空表示关键字搜索。
  String? _tag;
  int _current = 1;
  SearchPhase _phase = SearchPhase.idle;
  List<WorkItem> _items = const <WorkItem>[];
  int _total = 0;
  String? _selectedSource;
  List<CatalogSource> _sources = const <CatalogSource>[];
  List<String> _hotKeywords = const <String>[];
  String? _error;
  String? _errorDetail;
  List<SearchSourceHealth> _sourceWarnings = const <SearchSourceHealth>[];
  bool _sourcesLoading = false;
  bool _disposed = false;
  int _requestId = 0;

  WorkType get type => _type;
  String get keyword => _keyword;

  /// 标签搜索的标签；为空时按关键字搜索。
  String? get tag => _tag;
  int get current => _current;
  SearchPhase get phase => _phase;
  List<WorkItem> get items => _items;
  int get total => _total;
  String? get selectedSource => _selectedSource;
  List<CatalogSource> get sources => _sources;
  List<String> get hotKeywords => _hotKeywords;
  String? get error => _error;
  String? get errorDetail => _errorDetail;

  /// 当前类型下需要提示的来源。
  ///
  /// 番剧搜索只查 Bangumi 元数据，不直接查脚本源，所以不展示脚本源健康提示；
  /// 选中单个来源时，也只提示当前来源，避免把没有参与本次搜索的源报给用户。
  List<SearchSourceHealth> get sourceWarnings {
    if (_type == WorkType.anime) {
      return const <SearchSourceHealth>[];
    }
    final selected = _selectedSource;
    if (selected == null) {
      return _sourceWarnings;
    }
    return _sourceWarnings
        .where((item) => item.name == selected)
        .toList(growable: false);
  }

  bool get sourcesLoading => _sourcesLoading;

  bool get hasSearched => _keyword.isNotEmpty || _tag != null;
  bool get hasPrevious => _current > 1;
  bool get hasNext {
    if (_total > 0) {
      return _current * pageSize < _total;
    }
    return _items.length >= pageSize;
  }

  Future<void> initialize() async {
    unawaited(loadHotKeywords());
    await loadSources();
  }

  Future<void> loadSources() async {
    final requestedType = _type;
    _sourcesLoading = true;
    _notify();
    try {
      final sources = await repository.listSources(requestedType);
      // 期间切了类型：这份来源属于旧类型，写进去会让筛选栏出现搜不到结果的选项。
      if (_disposed || requestedType != _type) {
        return;
      }
      _sources = sources;
      if (_selectedSource != null &&
          !sources.any((item) => item.name == _selectedSource)) {
        _selectedSource = null;
      }
    } catch (error) {
      if (_disposed || requestedType != _type) {
        return;
      }
      // 来源列表失败不阻塞搜索，但要让用户知道筛选不可用。
      _sources = const <CatalogSource>[];
      if (_keyword.isEmpty) {
        _error = error is CatalogException ? error.message : '来源列表读取失败';
      }
    } finally {
      // 只有仍然是当前类型的请求才能结束加载态，否则会把新请求的 loading 提前关掉。
      if (!_disposed && requestedType == _type) {
        _sourcesLoading = false;
        _notify();
      }
    }
  }

  Future<void> loadHotKeywords() async {
    final keywords = await repository.hotKeywords();
    if (_disposed) {
      return;
    }
    _hotKeywords = keywords;
    _notify();
  }

  Future<void> changeType(WorkType type) async {
    if (_type == type) {
      return;
    }
    // 切换类型即让在途搜索失效，避免旧类型的结果写进新列表。
    _requestId++;
    _type = type;
    _selectedSource = null;
    _items = const <WorkItem>[];
    _total = 0;
    _current = 1;
    _error = null;
    _errorDetail = null;
    _sourceWarnings = const <SearchSourceHealth>[];
    // 标签只对番剧的 Bangumi 条目有效：切到其它类型时清掉标签，回到未搜索状态。
    if (_tag != null) {
      _tag = null;
      _keyword = '';
      _phase = SearchPhase.idle;
      _notify();
      await loadSources();
      return;
    }
    _notify();
    await loadSources();
    if (_keyword.isNotEmpty) {
      await search(_keyword);
    }
  }

  Future<void> selectSource(String? name) async {
    if (_selectedSource == name) {
      return;
    }
    _selectedSource = name;
    _notify();
    if (_tag != null) {
      // 标签模式没有关键词，切换来源后直接重发当前标签请求，避免界面选中项和结果不一致。
      await _load();
    } else if (_keyword.isNotEmpty) {
      await search(_keyword);
    }
  }

  /// 统一入口：普通文本按关键字搜索，`tag:萝莉` 按标签搜索。
  Future<void> search(String input) async {
    final text = input.trim();
    if (text.isEmpty) {
      clear();
      return;
    }
    final tag = parseTagInput(text);
    if (tag != null) {
      await searchByTag(tag);
      return;
    }
    _tag = null;
    _keyword = text;
    _current = 1;
    await _load();
  }

  /// 按标签搜索番剧，标签作为 Bangumi filter.tag 提交，而不是关键字。
  Future<void> searchByTag(String tag) async {
    final text = tag.trim();
    if (text.isEmpty) {
      clear();
      return;
    }
    _tag = text;
    _keyword = '';
    _current = 1;
    await _load();
  }

  /// 解析 `tag:` 前缀；不是标签输入时返回 null。
  static String? parseTagInput(String input) {
    final text = input.trim();
    final lower = text.toLowerCase();
    if (!lower.startsWith('tag:')) {
      return null;
    }
    final tag = text.substring(4).trim();
    return tag.isEmpty ? null : tag;
  }

  Future<void> retry() async {
    if (_keyword.isEmpty && _tag == null) {
      return;
    }
    await _load();
  }

  Future<void> nextPage() async {
    if (!hasNext || _phase == SearchPhase.loading) {
      return;
    }
    _current++;
    await _load();
  }

  Future<void> previousPage() async {
    if (!hasPrevious || _phase == SearchPhase.loading) {
      return;
    }
    _current--;
    await _load();
  }

  void clear() {
    // 清空后，之前发出的搜索请求即使失败也不能把页面改成“搜索失败”。
    _requestId++;
    _keyword = '';
    _tag = null;
    _current = 1;
    _items = const <WorkItem>[];
    _total = 0;
    _phase = SearchPhase.idle;
    _error = null;
    _errorDetail = null;
    _sourceWarnings = const <SearchSourceHealth>[];
    _notify();
  }

  Future<void> _load() async {
    final requestId = ++_requestId;
    _phase = SearchPhase.loading;
    _error = null;
    _errorDetail = null;
    _sourceWarnings = const <SearchSourceHealth>[];
    _notify();

    try {
      final page = await repository.search(
        keyword: _keyword,
        type: _type,
        current: _current,
        pageSize: pageSize,
        sources: _selectedSource == null
            ? const <String>{}
            : <String>{_selectedSource!},
        tagsInclude: _tag == null ? const <String>[] : <String>[_tag!],
      );
      if (_disposed || requestId != _requestId) {
        return;
      }
      _items = page.items;
      _total = page.total;
      _sourceWarnings = page.sourceWarnings;
      _phase = page.items.isEmpty ? SearchPhase.empty : SearchPhase.ready;
    } catch (error) {
      if (_disposed || requestId != _requestId) {
        return;
      }
      _items = const <WorkItem>[];
      _phase = SearchPhase.failed;
      _sourceWarnings = const <SearchSourceHealth>[];
      if (error is CatalogException) {
        _error = error.message;
        _errorDetail = error.detail;
      } else {
        _error = '搜索失败';
        _errorDetail = error.toString();
      }
    } finally {
      _notify();
    }
  }

  void _notify() {
    if (!_disposed) {
      notifyListeners();
    }
  }

  @override
  void dispose() {
    _disposed = true;
    super.dispose();
  }
}
