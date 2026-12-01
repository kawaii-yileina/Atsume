import 'dart:async';

import 'package:flutter/foundation.dart';

import '../../../core/logging/app_logger.dart';
import '../../catalog/data/catalog_repository.dart' show CatalogException;
import '../../catalog/model/work_models.dart'
    show CatalogSource, SearchSourceHealth;
import '../data/gallery_repository.dart';
import '../model/gallery_models.dart';

enum GalleryPhase { idle, loading, ready, empty, failed }

/// 图库搜索状态：类型、来源、关键词与分页。
///
/// 页面只负责布局；这里不直接发 HTTP，测试时可以换成假仓库。
class GallerySearchController extends ChangeNotifier {
  GallerySearchController({required this.repository});

  final GalleryRepository repository;

  /// 后端 `SearchRequest` 限制每页最多 20 条，这里必须与后端保持一致，
  /// 否则请求会被参数校验直接拒绝，分页总数也会算错。
  static const int pageSize = 20;

  GalleryType _type = GalleryType.album;
  String _keyword = '';
  int _current = 1;
  GalleryPhase _phase = GalleryPhase.idle;
  List<GalleryEntry> _items = const <GalleryEntry>[];
  int _total = 0;
  String? _selectedSource;
  List<CatalogSource> _sources = const <CatalogSource>[];
  List<String> _hotKeywords = const <String>[];
  Set<String> _favoritedKeys = const <String>{};
  String? _error;
  String? _errorDetail;
  List<SearchSourceHealth> _sourceWarnings = const <SearchSourceHealth>[];
  String? _sourcesError;
  bool _sourcesLoading = false;
  bool _disposed = false;
  int _requestId = 0;

  GalleryType get type => _type;
  String get keyword => _keyword;
  int get current => _current;
  GalleryPhase get phase => _phase;
  List<GalleryEntry> get items => _items;
  int get total => _total;
  String? get selectedSource => _selectedSource;
  List<CatalogSource> get sources => _sources;
  List<String> get hotKeywords => _hotKeywords;
  Set<String> get favoritedKeys => _favoritedKeys;
  String? get error => _error;
  String? get errorDetail => _errorDetail;

  /// 当前选中来源下需要提示的失败来源；未选中时提示全部。
  List<SearchSourceHealth> get sourceWarnings {
    final selected = _selectedSource;
    if (selected == null) {
      return _sourceWarnings;
    }
    return _sourceWarnings
        .where((item) => item.name == selected)
        .toList(growable: false);
  }

  String? get sourcesError => _sourcesError;
  bool get sourcesLoading => _sourcesLoading;

  bool get hasSearched => _keyword.isNotEmpty;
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
    _sourcesError = null;
    _notify();
    try {
      final sources = await repository.listSources(requestedType);
      if (_disposed || requestedType != _type) {
        return;
      }
      _sources = sources;
      if (_selectedSource != null &&
          !sources.any((item) => item.name == _selectedSource)) {
        _selectedSource = null;
      }
    } catch (error, stackTrace) {
      if (_disposed || requestedType != _type) {
        return;
      }
      // 来源列表失败不阻塞搜索，但要把原因留下来，不能显示成“没有配置来源”。
      _sources = const <CatalogSource>[];
      _sourcesError = error is CatalogException ? error.message : '图库来源读取失败';
      AppLogger.instance.warn(
        '图库来源读取失败：type=${requestedType.name}',
        error: error is CatalogException ? error.detail : error,
        stackTrace: stackTrace,
      );
    } finally {
      if (!_disposed && requestedType == _type) {
        _sourcesLoading = false;
        _notify();
      }
    }
  }

  Future<void> loadHotKeywords() async {
    try {
      final keywords = await repository.hotKeywords();
      if (_disposed) {
        return;
      }
      _hotKeywords = keywords;
      _notify();
    } catch (error, stackTrace) {
      // 热门词只是辅助入口，失败时不能影响搜索，但必须在日志里留下原因。
      AppLogger.instance.warn(
        '热门关键词读取失败',
        error: error,
        stackTrace: stackTrace,
      );
    }
  }

  Future<void> changeType(GalleryType type) async {
    if (_type == type) {
      return;
    }
    // 切换类型即让在途搜索失效，避免旧类型的结果写进新列表。
    _requestId++;
    _type = type;
    _selectedSource = null;
    _items = const <GalleryEntry>[];
    _total = 0;
    _current = 1;
    _error = null;
    _errorDetail = null;
    _sourceWarnings = const <SearchSourceHealth>[];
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
    if (_keyword.isNotEmpty) {
      await search(_keyword);
    }
  }

  Future<void> search(String keyword) async {
    final text = keyword.trim();
    if (text.isEmpty) {
      clear();
      return;
    }
    _keyword = text;
    _current = 1;
    await _load();
  }

  Future<void> retry() async {
    if (_keyword.isEmpty) {
      return;
    }
    await _load();
  }

  Future<void> nextPage() async {
    if (!hasNext || _phase == GalleryPhase.loading) {
      return;
    }
    _current++;
    await _load();
  }

  Future<void> previousPage() async {
    if (!hasPrevious || _phase == GalleryPhase.loading) {
      return;
    }
    _current--;
    await _load();
  }

  bool isFavorited(GalleryEntry entry) {
    return _favoritedKeys.contains(entry.favoriteCompositeKey);
  }

  void markFavorited(GalleryEntry entry, bool favorited) {
    final key = entry.favoriteCompositeKey;
    if (favorited) {
      _favoritedKeys = <String>{..._favoritedKeys, key};
    } else {
      _favoritedKeys = <String>{..._favoritedKeys}..remove(key);
    }
    _notify();
  }

  void clear() {
    // 清空后，之前发出的搜索请求即使失败也不能把页面改成“检索失败”。
    _requestId++;
    _keyword = '';
    _current = 1;
    _items = const <GalleryEntry>[];
    _total = 0;
    _phase = GalleryPhase.idle;
    _error = null;
    _errorDetail = null;
    _sourceWarnings = const <SearchSourceHealth>[];
    _notify();
  }

  Future<void> _load() async {
    final requestId = ++_requestId;
    _phase = GalleryPhase.loading;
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
      );
      if (_disposed || requestId != _requestId) {
        return;
      }
      _items = page.items;
      _total = page.total;
      _favoritedKeys = page.favoritedKeys;
      _sourceWarnings = page.sourceWarnings;
      _phase = page.items.isEmpty ? GalleryPhase.empty : GalleryPhase.ready;
    } catch (error, stackTrace) {
      if (_disposed || requestId != _requestId) {
        return;
      }
      _items = const <GalleryEntry>[];
      _phase = GalleryPhase.failed;
      _sourceWarnings = const <SearchSourceHealth>[];
      if (error is CatalogException) {
        _error = error.message;
        _errorDetail = error.detail;
        AppLogger.instance.error(
          '图库检索失败：type=${_type.name}，关键词=$_keyword，原因：${error.message}',
          error: error.detail,
          stackTrace: stackTrace,
        );
      } else {
        _error = '图库检索失败';
        _errorDetail = error.toString();
        AppLogger.instance.error(
          '图库检索失败：type=${_type.name}，关键词=$_keyword',
          error: error,
          stackTrace: stackTrace,
        );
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
