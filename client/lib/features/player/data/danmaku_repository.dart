import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/backend/backend_controller.dart';
import '../../../core/backend/local_api_client.dart';
import '../model/danmaku_models.dart';

/// 弹幕接口报错，带一条可以直接展示的中文原因。
class DanmakuException implements Exception {
  const DanmakuException(this.message, {this.detail});

  final String message;
  final String? detail;

  @override
  String toString() => detail == null ? message : '$message：$detail';
}

/// 本地后端的弹幕接口。
class DanmakuRepository {
  const DanmakuRepository({required this.client});

  final LocalApiClient client;

  LocalApiClient get _client => client;

  Future<List<DanmakuSourceInfo>> sources() async {
    final data = await _request('GET', '/work/danmaku/sources');
    return (data as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(DanmakuSourceInfo.fromJson)
        .toList();
  }

  Future<List<DanmakuAnime>> search({
    required String source,
    required String keyword,
  }) async {
    final data = await _request(
      'GET',
      '/work/danmaku/search',
      query: <String, String>{'source': source, 'keyword': keyword},
    );
    return (data as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(DanmakuAnime.fromJson)
        .toList();
  }

  Future<DanmakuMatch> match({
    required String source,
    required int bangumiId,
    required String title,
    required String airDate,
    required int episode,
  }) async {
    final data = await _request(
      'GET',
      '/work/danmaku/match',
      query: <String, String>{
        'source': source,
        if (bangumiId > 0) 'bangumiId': '$bangumiId',
        'title': title,
        'airDate': airDate,
        'episode': '$episode',
      },
      timeout: const Duration(seconds: 40),
    );
    if (data is! Map<String, dynamic>) {
      throw const DanmakuException('弹幕匹配返回了无法识别的数据');
    }
    return DanmakuMatch.fromJson(data);
  }

  Future<DanmakuMatch> matchByAnime({
    required String source,
    required String animeId,
    required int episode,
  }) async {
    final data = await _request(
      'GET',
      '/work/danmaku/match',
      query: <String, String>{
        'source': source,
        'animeId': animeId,
        'episode': '$episode',
      },
    );
    if (data is! Map<String, dynamic>) {
      throw const DanmakuException('弹幕匹配返回了无法识别的数据');
    }
    return DanmakuMatch.fromJson(data);
  }

  Future<List<DanmakuEpisode>> episodes({
    required String source,
    required String animeId,
  }) async {
    final data = await _request(
      'GET',
      '/work/danmaku/episodes',
      query: <String, String>{'source': source, 'animeId': animeId},
    );
    return (data as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(DanmakuEpisode.fromJson)
        .toList();
  }

  Future<List<DanmakuComment>> comments({
    required String source,
    required String episodeId,
  }) async {
    final data = await _request(
      'GET',
      '/work/danmaku/comments',
      query: <String, String>{'source': source, 'episodeId': episodeId},
      timeout: const Duration(seconds: 40),
    );
    return (data as List<dynamic>? ?? <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(DanmakuComment.fromJson)
        .toList();
  }

  Future<dynamic> _request(
    String method,
    String path, {
    Map<String, String>? query,
    Duration timeout = const Duration(seconds: 20),
  }) async {
    try {
      return await _client.request(
        method,
        path,
        query: query,
        timeout: timeout,
      );
    } catch (error) {
      throw DanmakuException('弹幕服务请求失败', detail: '$error');
    }
  }
}

final Provider<DanmakuRepository> danmakuRepositoryProvider =
    Provider<DanmakuRepository>((ref) {
      return DanmakuRepository(client: ref.watch(localApiClientProvider));
    });
