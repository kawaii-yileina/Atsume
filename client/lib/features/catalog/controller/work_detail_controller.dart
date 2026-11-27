import 'dart:async';

import 'package:flutter/foundation.dart';

import '../data/catalog_repository.dart';
import '../data/work_detail_cache.dart';
import '../model/work_models.dart';

enum DetailPhase { loading, ready, failed }

/// 作品详情状态与选源弹窗的流式探测状态。
///
/// 打开详情只加载作品信息；探测由选源弹窗调用 [startProbe] 才启动。
class WorkDetailController extends ChangeNotifier {
  WorkDetailController({
    required this.repository,
    required this.item,
    this.cache,
  });

  final CatalogRepository repository;
  final WorkItem item;

  /// 详情快照；为空时退化为每次重新请求（测试默认走这条）。
  final WorkDetailCacheStore? cache;

  DetailPhase _phase = DetailPhase.loading;
  WorkDetail? _detail;
  String? _error;
  String? _errorDetail;
  bool _errorRequiresVerification = false;
  bool _disposed = false;

  /// 当前内容来自本地快照，还在等后端更新。
  bool _showingCachedDetail = false;
  DateTime? _cachedAt;
  String? _detailUpdateError;

  final List<SourceProbe> _probes = <SourceProbe>[];
  bool _probing = false;
  bool _probeDone = false;
  String? _probeError;
  StreamSubscription<SourceProbe>? _probeSubscription;

  /// 吐槽每页条数与后端一致；前端只按页追加，不假设总数。
  static const int commentPageSize = 20;

  final List<AnimeComment> _comments = <AnimeComment>[];
  int _commentTotal = 0;
  int _commentOffset = 0;
  int _commentGeneration = 0;
  bool _commentsLoading = false;
  bool _commentsLoaded = false;
  bool _commentsHasMore = false;
  String? _commentsError;

  List<AnimeCharacter> _characters = <AnimeCharacter>[];
  bool _charactersLoading = false;
  bool _charactersLoaded = false;
  int _characterGeneration = 0;
  String? _charactersError;

  DetailPhase get phase => _phase;
  WorkDetail? get detail => _detail;
  String? get error => _error;
  String? get errorDetail => _errorDetail;
  bool get errorRequiresVerification => _errorRequiresVerification;

  /// 是否正在显示本地快照（后端数据还没到或更新失败）。
  bool get showingCachedDetail => _showingCachedDetail;

  /// 快照的保存时间，用于界面说明“更新于 …”。
  DateTime? get cachedAt => _cachedAt;

  /// 后台更新失败的原因；有快照时不把整页变成错误页，只给一条提示。
  String? get detailUpdateError => _detailUpdateError;

  /// 快照是否已经超过可直接信任的窗口（剧集可能已更新）。
  bool get isCachedDetailStale {
    final at = _cachedAt;
    return at != null &&
        DateTime.now().difference(at) > WorkDetailCacheStore.staleAfter;
  }

  List<SourceProbe> get probes => _probes;
  bool get probing => _probing;
  bool get probeDone => _probeDone;
  String? get probeError => _probeError;

  List<AnimeComment> get comments => List.unmodifiable(_comments);
  int get commentTotal => _commentTotal;
  bool get commentsLoading => _commentsLoading;
  bool get commentsLoaded => _commentsLoaded;
  bool get commentsHasMore => _commentsHasMore;
  String? get commentsError => _commentsError;

  List<AnimeCharacter> get characters => List.unmodifiable(_characters);
  bool get charactersLoading => _charactersLoading;
  bool get charactersLoaded => _charactersLoaded;
  String? get charactersError => _charactersError;

  bool get hasReadySource =>
      _probes.any((item) => item.isReady && item.hasEntries);

  bool get hasVerificationSource =>
      _probes.any((item) => item.requiresVerification);

  /// 打开本机可见浏览器，让用户完成这个来源的人机验证。
  Future<CaptchaSession> startVerification(SourceProbe probe) {
    return startVerificationFor(
      source: probe.verifySource,
      url: probe.verifyUrl,
    );
  }

  Future<CaptchaSession> startVerificationFor({
    required String source,
    required String url,
  }) {
    return repository.startVerification(source: source, url: url);
  }

  Future<CaptchaSession> completeVerification(String id) {
    return repository.completeVerification(id);
  }

  Future<CaptchaSession> verificationStatus(String id) {
    return repository.verificationStatus(id);
  }

  Future<void> cancelVerification(String id) {
    return repository.cancelVerification(id);
  }

  Future<void> load() async {
    _phase = DetailPhase.loading;
    _error = null;
    _errorDetail = null;
    _errorRequiresVerification = false;
    _detailUpdateError = null;
    // 详情重新加载后 Bangumi 条目可能变化，吐槽和角色必须跟着重新取，不能沿用旧作品的数据。
    _resetComments();
    _characters = <AnimeCharacter>[];
    _charactersLoaded = false;
    _charactersError = null;
    _characterGeneration++;
    _notify();
    await _applyCachedDetail();
    try {
      final detail = await repository.loadDetail(
        url: item.detailUrl,
        title: item.title,
        type: item.type,
      );
      if (_disposed) {
        return;
      }
      _detail = detail;
      _phase = DetailPhase.ready;
      _showingCachedDetail = false;
      _cachedAt = null;
    } catch (error) {
      if (_disposed) {
        return;
      }
      if (_detail != null) {
        // 已经有快照时不退回错误页：内容仍可用，源站更新失败只提示一条。
        _phase = DetailPhase.ready;
        _showingCachedDetail = true;
        _detailUpdateError = error is CatalogException
            ? error.message
            : '暂时没能获取最新内容';
      } else {
        _phase = DetailPhase.failed;
        if (error is CatalogException) {
          _error = error.message;
          _errorDetail = error.detail;
          _errorRequiresVerification = error.requiresVerification;
        } else {
          _error = '作品详情加载失败';
          _errorDetail = error.toString();
        }
      }
    } finally {
      _notify();
    }
  }

  /// 读取本地快照并先渲染；没有快照时保持加载态。
  Future<void> _applyCachedDetail() async {
    final cacheStore = cache;
    if (cacheStore == null || _detail != null) {
      return;
    }
    final cached = await cacheStore
        .load(url: item.detailUrl, title: item.title, type: item.type)
        .timeout(
          // 磁盘极慢时也不能把页面卡在加载态；超时就当没有快照直接请求。
          const Duration(milliseconds: 400),
          onTimeout: () => null,
        );
    if (cached == null || _disposed) {
      return;
    }
    _detail = WorkDetail.fromJson(cached.data);
    _phase = DetailPhase.ready;
    _showingCachedDetail = true;
    _cachedAt = cached.savedAt;
    _notify();
  }

  /// 加载一页吐槽。
  ///
  /// [reset] 为 true 时从第一页重新取，用于首次进入或重试；否则按当前偏移追加。
  /// 页面滚动到底时重复调用是安全的，加载中或没有更多会直接返回。
  Future<void> loadComments({bool reset = false}) async {
    final subjectId = _detail?.animeMeta?.bangumiId ?? 0;
    if (subjectId <= 0 || _commentsLoading) {
      return;
    }
    if (!reset && _commentsLoaded && !_commentsHasMore) {
      return;
    }
    if (reset) {
      _resetComments();
    }
    final generation = _commentGeneration;
    _commentsLoading = true;
    _commentsError = null;
    _notify();
    try {
      final page = await repository.loadAnimeComments(
        subjectId: subjectId,
        offset: _commentOffset,
        limit: commentPageSize,
      );
      if (_disposed || generation != _commentGeneration) {
        return;
      }
      // 翻页期间新评论会插入，按 id 去重，避免同一层出现两条。
      final knownIds = _comments
          .where((comment) => comment.id > 0)
          .map((comment) => comment.id)
          .toSet();
      for (final comment in page.items) {
        if (comment.id == 0 || knownIds.add(comment.id)) {
          _comments.add(comment);
        }
      }
      _commentOffset += page.limit > 0 ? page.limit : page.items.length;
      _commentTotal = page.total;
      _commentsLoaded = true;
      _commentsHasMore = page.hasMore && page.items.isNotEmpty;
    } catch (error) {
      if (_disposed || generation != _commentGeneration) {
        return;
      }
      _commentsError = error is CatalogException
          ? error.message
          : '吐槽加载失败，请检查网络或代理后重试。';
      _commentsLoaded = true;
    } finally {
      if (!_disposed && generation == _commentGeneration) {
        _commentsLoading = false;
        _notify();
      }
    }
  }

  /// 加载角色表。角色变动少，成功一次后不再重复请求。
  Future<void> loadCharacters() async {
    final subjectId = _detail?.animeMeta?.bangumiId ?? 0;
    if (subjectId <= 0 || _charactersLoading || _charactersLoaded) {
      return;
    }
    _charactersLoading = true;
    _charactersError = null;
    final generation = _characterGeneration;
    _notify();
    try {
      final characters = await repository.loadAnimeCharacters(subjectId);
      if (_disposed || generation != _characterGeneration) {
        return;
      }
      _characters = characters;
      _charactersLoaded = true;
    } catch (error) {
      if (_disposed || generation != _characterGeneration) {
        return;
      }
      _charactersError = error is CatalogException
          ? error.message
          : '角色列表加载失败，请检查网络或代理后重试。';
    } finally {
      if (!_disposed && generation == _characterGeneration) {
        _charactersLoading = false;
        _notify();
      }
    }
  }

  void _resetComments() {
    _commentGeneration++;
    _comments.clear();
    _commentTotal = 0;
    _commentOffset = 0;
    _commentsLoading = false;
    _commentsLoaded = false;
    _commentsHasMore = false;
    _commentsError = null;
  }

  /// 开始流式探测来源。弹窗关闭时会取消；再次打开会重新探测。
  void startProbe() {
    if (_probing) {
      return;
    }
    _probeSubscription?.cancel();
    _probes.clear();
    _probeError = null;
    _probeDone = false;
    _probing = true;
    _notify();

    final title = _detail?.summary.title ?? item.title;
    final type = _detail?.summary.type ?? item.type;
    _probeSubscription = repository
        .probeSources(title: title, type: type, detailUrl: _probeDetailUrl())
        .listen(
          _onProbe,
          onError: (Object error) {
            if (_disposed) {
              return;
            }
            _probing = false;
            _probeDone = true;
            _probeError = error is CatalogException ? error.message : '播放源探测失败';
            _notify();
          },
          onDone: () {
            if (_disposed) {
              return;
            }
            _probing = false;
            _probeDone = true;
            _notify();
          },
        );
  }

  /// 探源时优先使用详情页的真实来源地址。
  ///
  /// 搜索卡片进入详情时，`summary.sourceUrl` 就是该作品在来源站的页面；
  /// 缓存或旧接口没有它时退回 `detailUrl`。来源站对完整标题的搜索排名并不可靠，
  /// 编号作品经常排到第一页之外，只按标题探测会出现“有详情但一个来源都没有”。
  String _probeDetailUrl() {
    final summary = _detail?.summary;
    if (summary != null) {
      if (summary.sourceUrl.isNotEmpty) {
        return summary.sourceUrl;
      }
      if (summary.detailUrl.isNotEmpty) {
        return summary.detailUrl;
      }
    }
    return item.detailUrl;
  }

  void _onProbe(SourceProbe probe) {
    if (_disposed) {
      return;
    }
    final index = _probes.indexWhere(
      (item) => item.sourceName == probe.sourceName,
    );
    if (index < 0) {
      _probes.add(probe);
    } else {
      _probes[index] = probe;
    }
    _notify();
  }

  void cancelProbe() {
    unawaited(_probeSubscription?.cancel());
    _probeSubscription = null;
    if (_probing) {
      _probing = false;
      _notify();
    }
  }

  /// 验证完成后重新探测全部来源。
  ///
  /// 不能直接复用 [startProbe] 的“正在探测就返回”：其他来源可能还在探测中，
  /// 这里先取消旧流再重来，保证新 Cookie 立刻生效。
  void restartProbe() {
    unawaited(_probeSubscription?.cancel());
    _probeSubscription = null;
    _probing = false;
    startProbe();
  }

  void _notify() {
    if (!_disposed) {
      notifyListeners();
    }
  }

  @override
  void dispose() {
    _disposed = true;
    unawaited(_probeSubscription?.cancel());
    super.dispose();
  }
}
