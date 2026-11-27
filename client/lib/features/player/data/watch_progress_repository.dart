import 'dart:async';
import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/backend/backend_controller.dart';
import '../../../core/backend/local_api_client.dart';
import '../../../core/backend/local_api_exception.dart';

/// 观看进度上报。
///
/// 单独拆一个仓库而不是塞进「我的」页，是因为写进度发生在播放过程中，
/// 页面即使没打开也要能报；读进度和删除记录由「我的」页负责。
abstract interface class WatchProgressRepository {
  Future<void> save({
    required String contentType,
    required String contentKey,
    required String title,
    String coverUrl = '',
    String detailUrl = '',
    String sourceName = '',
    int? unitIndex,
    String unitTitle = '',
    String unitUrl = '',
    int? positionSeconds,
    int? durationSeconds,
  });
}

final Provider<WatchProgressRepository> watchProgressRepositoryProvider =
    Provider<WatchProgressRepository>(
      (ref) => HttpWatchProgressRepository(
        client: ref.watch(localApiClientProvider),
      ),
    );

class HttpWatchProgressRepository implements WatchProgressRepository {
  HttpWatchProgressRepository({required this.client});

  final LocalApiClient client;

  @override
  Future<void> save({
    required String contentType,
    required String contentKey,
    required String title,
    String coverUrl = '',
    String detailUrl = '',
    String sourceName = '',
    int? unitIndex,
    String unitTitle = '',
    String unitUrl = '',
    int? positionSeconds,
    int? durationSeconds,
  }) async {
    await client.request(
      'PUT',
      '/work/progress',
      body: <String, Object?>{
        'contentType': contentType,
        'contentKey': contentKey,
        'title': title,
        'coverUrl': coverUrl,
        'detailUrl': detailUrl,
        'sourceName': sourceName,
        'unitIndex': unitIndex,
        'unitTitle': unitTitle,
        'unitUrl': unitUrl,
        'positionSeconds': positionSeconds,
        'durationSeconds': durationSeconds,
      },
      timeout: const Duration(seconds: 10),
    );
  }
}

/// 把播放状态翻译成观看进度，并按“换集立即写、播放中每 20 秒写一次”节流。
///
/// 进度是辅助数据：写入失败只记录调试日志，不能打断播放或弹错误。
class WatchProgressReporter {
  WatchProgressReporter({
    required this.repository,
    required this.contentType,
    required this.contentKey,
    required this.title,
    this.coverUrl = '',
    this.detailUrl = '',
    this.sourceName = '',
    this.minInterval = const Duration(seconds: 20),
    this.minPositionDelta = const Duration(seconds: 15),
  });

  final WatchProgressRepository repository;
  final String contentType;
  final String contentKey;
  final String title;
  final String coverUrl;
  final String detailUrl;
  final String sourceName;
  final Duration minInterval;
  final Duration minPositionDelta;

  int? _lastEpisodeIndex;
  Duration? _lastPosition;
  DateTime? _lastSavedAt;
  bool _saving = false;
  bool _disposed = false;

  /// 保存期间到达的最新进度；本轮写完后补写一次，避免退出或切集时丢掉最后一段。
  _ProgressSnapshot? _pending;

  /// 等待补写完成的调用方（`flush` 用）；补写结束后统一完成。
  Completer<void>? _pendingCompleter;

  bool get enabled => contentKey.isNotEmpty && title.isNotEmpty;

  /// 播放状态每次变化都会调用；只有满足节流条件才真正发请求。
  void onTick({
    required int episodeIndex,
    required String episodeTitle,
    required String episodeSourceUrl,
    required Duration position,
    required Duration duration,
  }) {
    if (!enabled || _disposed || _saving) {
      return;
    }
    if (position <= Duration.zero) {
      return;
    }
    final episodeChanged = _lastEpisodeIndex != episodeIndex;
    final savedRecently =
        _lastSavedAt != null &&
        DateTime.now().difference(_lastSavedAt!) < minInterval;
    final movedEnough =
        _lastPosition == null ||
        (position - _lastPosition!).abs() >= minPositionDelta;
    if (!episodeChanged && (savedRecently || !movedEnough)) {
      return;
    }
    unawaited(
      _persist(
        episodeIndex: episodeIndex,
        episodeTitle: episodeTitle,
        episodeSourceUrl: episodeSourceUrl,
        position: position,
        duration: duration,
      ),
    );
  }

  /// 离开剧场或暂停时立即落一次，避免最后几秒丢失。
  Future<void> flush({
    required int episodeIndex,
    required String episodeTitle,
    required String episodeSourceUrl,
    required Duration position,
    required Duration duration,
  }) {
    if (!enabled || _disposed || position <= Duration.zero) {
      return Future<void>.value();
    }
    return _persist(
      episodeIndex: episodeIndex,
      episodeTitle: episodeTitle,
      episodeSourceUrl: episodeSourceUrl,
      position: position,
      duration: duration,
    );
  }

  Future<void> _persist({
    required int episodeIndex,
    required String episodeTitle,
    required String episodeSourceUrl,
    required Duration position,
    required Duration duration,
  }) {
    final snapshot = _ProgressSnapshot(
      episodeIndex: episodeIndex,
      episodeTitle: episodeTitle,
      episodeSourceUrl: episodeSourceUrl,
      position: position,
      duration: duration,
    );
    if (_saving) {
      // 正在写入时不能直接丢弃：退出剧场那一跳常常正好落在写入窗口内。
      _pending = snapshot;
      return (_pendingCompleter ??= Completer<void>()).future;
    }
    return _drain(snapshot);
  }

  /// 串行写入：先写当前快照，再把保存期间到达的最新快照补写一次。
  Future<void> _drain(_ProgressSnapshot snapshot) async {
    _saving = true;
    try {
      await _write(snapshot);
      while (_pending != null) {
        final next = _pending!;
        _pending = null;
        await _write(next);
      }
    } finally {
      _saving = false;
      final completer = _pendingCompleter;
      _pendingCompleter = null;
      if (completer != null && !completer.isCompleted) {
        completer.complete();
      }
    }
  }

  Future<void> _write(_ProgressSnapshot snapshot) async {
    try {
      await repository.save(
        contentType: contentType,
        contentKey: contentKey,
        title: title,
        coverUrl: coverUrl,
        detailUrl: detailUrl,
        sourceName: sourceName,
        unitIndex: snapshot.episodeIndex,
        unitTitle: snapshot.episodeTitle,
        unitUrl: snapshot.episodeSourceUrl,
        positionSeconds: snapshot.position.inSeconds,
        durationSeconds: snapshot.duration.inSeconds > 0
            ? snapshot.duration.inSeconds
            : null,
      );
      _lastEpisodeIndex = snapshot.episodeIndex;
      _lastPosition = snapshot.position;
      _lastSavedAt = DateTime.now();
    } on SocketException {
      // 后端暂时不可达时静默跳过，下一次节流点再试。
    } on IOException {
      // 响应不完整、连接被重置等异常同样跳过，不能变成未处理的异步错误。
    } on CatalogException {
      // 进度过期或作品被移除属于正常情况，不影响播放。
    }
  }

  void dispose() {
    _disposed = true;
  }
}

/// 一次待写入的播放进度快照。
class _ProgressSnapshot {
  _ProgressSnapshot({
    required this.episodeIndex,
    required this.episodeTitle,
    required this.episodeSourceUrl,
    required this.position,
    required this.duration,
  });

  final int episodeIndex;
  final String episodeTitle;
  final String episodeSourceUrl;
  final Duration position;
  final Duration duration;
}
