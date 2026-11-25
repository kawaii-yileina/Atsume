import 'dart:async';

import 'package:flutter/foundation.dart';

import '../data/danmaku_repository.dart';
import '../model/danmaku_models.dart';
import '../model/playback_session.dart';

/// 剧场弹幕状态。
///
/// 负责选源、自动匹配、分集切换和显示参数；真正的绘制交给
/// `canvas_danmaku` 的组件，这里不碰动画和轨道。
class PlayerDanmakuController extends ChangeNotifier {
  PlayerDanmakuController({required this.repository, required this.session})
    : _playbackEpisodeIndex = session.initialEpisodeIndex;

  final DanmakuRepository repository;
  final PlaybackSession session;

  bool _enabled = true;
  bool _loading = false;
  bool _disposed = false;
  int _loadToken = 0;

  String? _error;
  String _statusMessage = '';
  List<DanmakuSourceInfo> _sources = const <DanmakuSourceInfo>[];
  String _sourceId = 'bilibili';
  DanmakuAnime? _anime;
  List<DanmakuEpisode> _episodes = const <DanmakuEpisode>[];
  int _selectedEpisodeIndex = -1;
  int _playbackEpisodeIndex;
  List<DanmakuComment> _comments = const <DanmakuComment>[];

  double _fontSize = 18;
  double _opacity = 0.9;
  double _durationSeconds = 9;
  double _displayArea = 0.75;
  double _timeOffsetSeconds = 0;
  bool _hideTop = false;
  bool _hideBottom = false;
  bool _hideScroll = false;

  bool get enabled => _enabled;
  bool get loading => _loading;
  String? get error => _error;
  String get statusMessage => _statusMessage;
  List<DanmakuSourceInfo> get sources => _sources;
  String get sourceId => _sourceId;
  DanmakuAnime? get anime => _anime;
  List<DanmakuEpisode> get episodes => _episodes;
  int get selectedEpisodeIndex => _selectedEpisodeIndex;
  List<DanmakuComment> get comments => _comments;
  bool get hasComments => _comments.isNotEmpty;

  double get fontSize => _fontSize;
  double get opacity => _opacity;
  double get durationSeconds => _durationSeconds;
  double get displayArea => _displayArea;
  double get timeOffsetSeconds => _timeOffsetSeconds;
  bool get hideTop => _hideTop;
  bool get hideBottom => _hideBottom;
  bool get hideScroll => _hideScroll;

  String get sourceName {
    for (final source in _sources) {
      if (source.id == _sourceId) {
        return source.name;
      }
    }
    return _sourceId == 'bilibili' ? 'B站' : _sourceId;
  }

  DanmakuSourceInfo? get sourceInfo {
    for (final source in _sources) {
      if (source.id == _sourceId) {
        return source;
      }
    }
    return null;
  }

  /// 首次打开播放器时加载源列表并自动匹配。
  Future<void> start() async {
    _loading = true;
    _error = null;
    _notify();
    try {
      _sources = await repository.sources();
      final preferred = _sources.where(
        (source) => source.enabled && source.id == _sourceId,
      );
      final enabledSources = _sources.where((source) => source.enabled);
      if (preferred.isEmpty) {
        if (enabledSources.isEmpty) {
          _loading = false;
          _statusMessage = '没有可用的弹幕源';
          _error = _sources
              .map((source) => source.message)
              .where((message) => message.isNotEmpty)
              .join('；');
          _notify();
          return;
        }
        _sourceId = enabledSources.first.id;
      }
    } catch (error) {
      _loading = false;
      _error = '弹幕源加载失败：$error';
      _notify();
      return;
    }
    await _autoMatch();
  }

  /// 切换集数后重新匹配。index 从 0 开始。
  Future<void> onEpisodeChanged(int index) async {
    if (index < 0 || index >= session.episodes.length) {
      return;
    }
    _playbackEpisodeIndex = index;
    _selectedEpisodeIndex = -1;
    await _autoMatch();
  }

  Future<void> selectSource(String sourceId) async {
    if (sourceId == _sourceId) {
      return;
    }
    DanmakuSourceInfo? info;
    for (final source in _sources) {
      if (source.id == sourceId) {
        info = source;
        break;
      }
    }
    if (info != null && !info.enabled) {
      _error = info.message.isEmpty ? '这个弹幕源不可用' : info.message;
      _notify();
      return;
    }
    _sourceId = sourceId;
    _anime = null;
    _episodes = const <DanmakuEpisode>[];
    _selectedEpisodeIndex = -1;
    _comments = const <DanmakuComment>[];
    await _autoMatch();
  }

  /// 手动选定番剧和分集。用于源选择弹窗。
  Future<void> applySelection({
    required String sourceId,
    required DanmakuAnime anime,
    required List<DanmakuEpisode> episodes,
    required int episodeIndex,
  }) async {
    if (episodes.isEmpty ||
        episodeIndex < 0 ||
        episodeIndex >= episodes.length) {
      _error = '这个番剧没有可用的分集';
      _notify();
      return;
    }
    _sourceId = sourceId;
    _anime = anime;
    _episodes = episodes;
    _selectedEpisodeIndex = episodeIndex;
    await _loadComments();
  }

  Future<void> selectEpisode(int index) async {
    if (index < 0 || index >= _episodes.length) {
      return;
    }
    _selectedEpisodeIndex = index;
    await _loadComments();
  }

  Future<void> reload() => _autoMatch();

  Future<List<DanmakuAnime>> search({
    required String sourceId,
    required String keyword,
  }) {
    return repository.search(source: sourceId, keyword: keyword);
  }

  Future<List<DanmakuEpisode>> loadEpisodes({
    required String sourceId,
    required String animeId,
  }) {
    return repository.episodes(source: sourceId, animeId: animeId);
  }

  Future<List<DanmakuEpisode>> loadEpisodesForAnime(DanmakuAnime anime) {
    return repository.episodes(source: anime.source, animeId: anime.id);
  }

  /// 按番剧和集号重新读取弹幕。手动选源后也走这里。
  Future<DanmakuMatch> matchAnime(DanmakuAnime anime, int episodeIndex) {
    return repository.matchByAnime(
      source: anime.source,
      animeId: anime.id,
      episode: episodeIndex + 1,
    );
  }

  void setEnabled(bool value) {
    if (_enabled == value) {
      return;
    }
    _enabled = value;
    _notify();
  }

  void toggle() => setEnabled(!_enabled);

  void setFontSize(double value) {
    _fontSize = value.clamp(14, 28);
    _notify();
  }

  void setOpacity(double value) {
    _opacity = value.clamp(0.3, 1.0);
    _notify();
  }

  void setDuration(double value) {
    _durationSeconds = value.clamp(5, 16);
    _notify();
  }

  void setDisplayArea(double value) {
    _displayArea = value.clamp(0.4, 1.0);
    _notify();
  }

  void setTimeOffset(double value) {
    _timeOffsetSeconds = value.clamp(-30.0, 30.0);
    _notify();
  }

  void setHideTop(bool value) {
    _hideTop = value;
    _notify();
  }

  void setHideBottom(bool value) {
    _hideBottom = value;
    _notify();
  }

  void setHideScroll(bool value) {
    _hideScroll = value;
    _notify();
  }

  Future<void> _autoMatch() async {
    final token = ++_loadToken;
    _loading = true;
    _error = null;
    _statusMessage = '';
    _comments = const <DanmakuComment>[];
    _notify();
    try {
      final episode = session.episodes[_playbackEpisodeIndex];
      final match = await repository.match(
        source: _sourceId,
        bangumiId: session.bangumiId,
        title: session.seriesTitle,
        airDate: session.airDate,
        episode: episode.index,
      );
      if (token != _loadToken || _disposed) {
        return;
      }
      _anime = match.anime;
      _episodes = match.episodes;
      _selectedEpisodeIndex =
          match.matchedEpisodeIndex >= 0 &&
              match.matchedEpisodeIndex < match.episodes.length
          ? match.matchedEpisodeIndex
          : -1;
      _statusMessage = match.message;
      if (_selectedEpisodeIndex < 0) {
        _loading = false;
        _notify();
        return;
      }
      await _loadComments(token: token);
    } catch (error) {
      if (token != _loadToken || _disposed) {
        return;
      }
      _loading = false;
      _error = '自动匹配弹幕失败：$error';
      _notify();
    }
  }

  Future<void> _loadComments({int? token}) async {
    final currentToken = token ?? ++_loadToken;
    if (_selectedEpisodeIndex < 0 ||
        _selectedEpisodeIndex >= _episodes.length) {
      return;
    }
    final episode = _episodes[_selectedEpisodeIndex];
    _loading = true;
    _error = null;
    _comments = const <DanmakuComment>[];
    if (token == null) {
      _notify();
    }
    try {
      final comments = await repository.comments(
        source: _sourceId,
        episodeId: episode.id,
      );
      if (currentToken != _loadToken || _disposed) {
        return;
      }
      _comments = comments;
      if (comments.isEmpty) {
        _statusMessage = '这一集暂时没有弹幕';
      } else {
        _statusMessage = '${episode.title} · ${comments.length} 条弹幕';
        _enabled = true;
      }
    } catch (error) {
      if (currentToken != _loadToken || _disposed) {
        return;
      }
      _error = '弹幕加载失败：$error';
    } finally {
      if (currentToken == _loadToken && !_disposed) {
        _loading = false;
        _notify();
      }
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
    _loadToken++;
    super.dispose();
  }
}
