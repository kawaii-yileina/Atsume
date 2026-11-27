import 'package:flutter/foundation.dart';

import '../../favorites/model/favorite_status.dart';
import '../data/download_scanner.dart';
import '../data/mine_repository.dart';
import '../model/content_category.dart';
import '../model/mine_models.dart';

/// 「我的」页的加载阶段（每个分区独立）。
enum MinePhase { idle, loading, ready, failed }

/// 「我的」页状态：收藏、观看记录、下载三块独立加载，互不阻塞。
class MineController extends ChangeNotifier {
  MineController({
    required this.repository,
    required this.scanner,
    required this.downloadRoot,
  });

  final MineRepository repository;
  final DownloadScanner scanner;

  String downloadRoot;

  static const int favoritePageSize = 24;
  static const int progressPageSize = 20;

  MineSection _section = MineSection.favorites;
  MineSection get section => _section;

  FavoriteStatus _favoriteStatus = FavoriteStatus.wish;
  FavoriteStatus get favoriteStatus => _favoriteStatus;

  ContentCategory _favoriteCategory = ContentCategory.all;
  ContentCategory get favoriteCategory => _favoriteCategory;

  ContentCategory _progressCategory = ContentCategory.all;
  ContentCategory get progressCategory => _progressCategory;

  final List<FavoriteEntry> _favorites = <FavoriteEntry>[];
  List<FavoriteEntry> get favorites =>
      List<FavoriteEntry>.unmodifiable(_favorites);

  MinePhase _favoritePhase = MinePhase.idle;
  MinePhase get favoritePhase => _favoritePhase;

  String? _favoriteError;
  String? get favoriteError => _favoriteError;

  int _favoriteTotal = 0;
  int get favoriteTotal => _favoriteTotal;

  int _favoritePage = 0;
  bool _favoriteHasNext = false;
  bool get favoriteHasNext => _favoriteHasNext;

  bool _favoriteLoadingMore = false;
  bool get favoriteLoadingMore => _favoriteLoadingMore;

  final List<ProgressEntry> _progress = <ProgressEntry>[];
  List<ProgressEntry> get progress =>
      List<ProgressEntry>.unmodifiable(_progress);

  MinePhase _progressPhase = MinePhase.idle;
  MinePhase get progressPhase => _progressPhase;

  String? _progressError;
  String? get progressError => _progressError;

  int _progressTotal = 0;
  int get progressTotal => _progressTotal;

  int _progressPage = 0;
  bool _progressHasNext = false;
  bool get progressHasNext => _progressHasNext;

  bool _progressLoadingMore = false;
  bool get progressLoadingMore => _progressLoadingMore;

  final List<DownloadFolderEntry> _downloads = <DownloadFolderEntry>[];
  List<DownloadFolderEntry> get downloads =>
      List<DownloadFolderEntry>.unmodifiable(_downloads);

  MinePhase _downloadPhase = MinePhase.idle;
  MinePhase get downloadPhase => _downloadPhase;

  String? _downloadError;
  String? get downloadError => _downloadError;

  bool _disposed = false;

  /// 收藏/观看记录/下载各有一个请求代次：切换筛选或重新加载时自增，
  /// 先发后到的响应据此丢弃，避免旧筛选的结果覆盖新列表。
  int _favoriteGeneration = 0;
  int _progressGeneration = 0;
  int _downloadGeneration = 0;

  /// 首屏只加载当前分区；其余分区在用户第一次切过去时再请求。
  Future<void> initialize() async {
    await _ensureSectionLoaded(_section);
  }

  Future<void> switchSection(MineSection next) async {
    if (_section == next) {
      return;
    }
    _section = next;
    _notify();
    await _ensureSectionLoaded(next);
  }

  Future<void> _ensureSectionLoaded(MineSection section) async {
    switch (section) {
      case MineSection.favorites:
        if (_favoritePhase == MinePhase.idle ||
            _favoritePhase == MinePhase.failed) {
          await reloadFavorites();
        }
        break;
      case MineSection.progress:
        if (_progressPhase == MinePhase.idle ||
            _progressPhase == MinePhase.failed) {
          await reloadProgress();
        }
        break;
      case MineSection.downloads:
        if (_downloadPhase == MinePhase.idle ||
            _downloadPhase == MinePhase.failed) {
          await reloadDownloads();
        }
        break;
    }
  }

  Future<void> switchFavoriteStatus(FavoriteStatus status) async {
    if (_favoriteStatus == status) {
      return;
    }
    _favoriteStatus = status;
    _favorites.clear();
    _favoritePage = 0;
    _favoriteHasNext = false;
    _favoritePhase = MinePhase.loading;
    _favoriteError = null;
    _notify();
    await reloadFavorites();
  }

  /// 切换内容分类；和收藏状态是「与」的关系，两者都会带到接口上。
  Future<void> switchFavoriteCategory(ContentCategory category) async {
    if (_favoriteCategory == category) {
      return;
    }
    _favoriteCategory = category;
    _favorites.clear();
    _favoritePage = 0;
    _favoriteTotal = 0;
    _favoriteHasNext = false;
    _favoritePhase = MinePhase.loading;
    _favoriteError = null;
    _notify();
    await reloadFavorites();
  }

  Future<void> reloadFavorites() async {
    final generation = ++_favoriteGeneration;
    _favoritePhase = MinePhase.loading;
    _favoriteError = null;
    _notify();
    try {
      final page = await repository.listFavorites(
        status: _favoriteStatus,
        category: _favoriteCategory,
        current: 1,
        pageSize: favoritePageSize,
      );
      if (_disposed || generation != _favoriteGeneration) {
        return;
      }
      _favorites
        ..clear()
        ..addAll(page.items);
      _favoritePage = 1;
      _favoriteTotal = page.total;
      _favoriteHasNext = page.hasNext;
      _favoritePhase = MinePhase.ready;
    } catch (error) {
      if (_disposed || generation != _favoriteGeneration) {
        return;
      }
      _favoritePhase = MinePhase.failed;
      _favoriteError = _messageOf(error);
    }
    _notify();
  }

  Future<void> loadMoreFavorites() async {
    if (_favoriteLoadingMore || !_favoriteHasNext) {
      return;
    }
    final generation = _favoriteGeneration;
    _favoriteLoadingMore = true;
    _notify();
    try {
      final page = await repository.listFavorites(
        status: _favoriteStatus,
        category: _favoriteCategory,
        current: _favoritePage + 1,
        pageSize: favoritePageSize,
      );
      // 期间切换了筛选或重新加载：这一页属于旧列表，直接丢弃。
      if (_disposed || generation != _favoriteGeneration) {
        return;
      }
      _favorites.addAll(page.items);
      _favoritePage += 1;
      _favoriteTotal = page.total;
      _favoriteHasNext = page.hasNext;
    } catch (error) {
      if (_disposed || generation != _favoriteGeneration) {
        return;
      }
      _favoriteError = _messageOf(error);
    } finally {
      _favoriteLoadingMore = false;
      _notify();
    }
  }

  /// 收藏菜单改变状态后同步列表：换了分类就从当前列表移除。
  void onFavoriteChanged(FavoriteEntry entry, FavoriteStatus? status) {
    if (status == null || status != _favoriteStatus) {
      final before = _favorites.length;
      _favorites.removeWhere((item) => item.id == entry.id);
      if (_favorites.length < before && _favoriteTotal > 0) {
        _favoriteTotal -= 1;
      }
      _notify();
    }
  }

  /// 切换观看记录的内容分类；清空当前列表后重新查询，避免分页错位。
  Future<void> switchProgressCategory(ContentCategory category) async {
    if (_progressCategory == category) {
      return;
    }
    _progressCategory = category;
    _progress.clear();
    _progressPage = 0;
    _progressTotal = 0;
    _progressHasNext = false;
    _progressPhase = MinePhase.loading;
    _progressError = null;
    _notify();
    await reloadProgress();
  }

  Future<void> reloadProgress() async {
    final generation = ++_progressGeneration;
    _progressPhase = MinePhase.loading;
    _progressError = null;
    _notify();
    try {
      final page = await repository.listProgress(
        category: _progressCategory,
        current: 1,
        pageSize: progressPageSize,
      );
      if (_disposed || generation != _progressGeneration) {
        return;
      }
      _progress
        ..clear()
        ..addAll(page.items);
      _progressPage = 1;
      _progressTotal = page.total;
      _progressHasNext = page.hasNext;
      _progressPhase = MinePhase.ready;
    } catch (error) {
      if (_disposed || generation != _progressGeneration) {
        return;
      }
      _progressPhase = MinePhase.failed;
      _progressError = _messageOf(error);
    }
    _notify();
  }

  Future<void> loadMoreProgress() async {
    if (_progressLoadingMore || !_progressHasNext) {
      return;
    }
    final generation = _progressGeneration;
    _progressLoadingMore = true;
    _notify();
    try {
      final page = await repository.listProgress(
        category: _progressCategory,
        current: _progressPage + 1,
        pageSize: progressPageSize,
      );
      if (_disposed || generation != _progressGeneration) {
        return;
      }
      _progress.addAll(page.items);
      _progressPage += 1;
      _progressTotal = page.total;
      _progressHasNext = page.hasNext;
    } catch (error) {
      if (_disposed || generation != _progressGeneration) {
        return;
      }
      _progressError = _messageOf(error);
    } finally {
      _progressLoadingMore = false;
      _notify();
    }
  }

  Future<void> deleteProgress(ProgressEntry entry) async {
    try {
      await repository.deleteProgress(entry.id);
      _progress.removeWhere((item) => item.id == entry.id);
      if (_progressTotal > 0) {
        _progressTotal -= 1;
      }
      _notify();
    } catch (error) {
      _progressError = _messageOf(error);
      _notify();
      rethrow;
    }
  }

  Future<void> reloadDownloads() async {
    final generation = ++_downloadGeneration;
    _downloadPhase = MinePhase.loading;
    _downloadError = null;
    _notify();
    try {
      final folders = await scanner.scan(downloadRoot);
      if (_disposed || generation != _downloadGeneration) {
        return;
      }
      _downloads
        ..clear()
        ..addAll(folders);
      _downloadPhase = MinePhase.ready;
    } catch (error) {
      if (_disposed || generation != _downloadGeneration) {
        return;
      }
      _downloadPhase = MinePhase.failed;
      _downloadError = _messageOf(error);
    }
    _notify();
  }

  /// 设置里改过下载目录后，只刷新下载分区。
  Future<void> updateDownloadRoot(String path) async {
    if (path == downloadRoot) {
      return;
    }
    downloadRoot = path;
    await reloadDownloads();
  }

  String _messageOf(Object error) {
    final text = error.toString();
    return text.isEmpty ? '加载失败，请稍后重试。' : text;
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
