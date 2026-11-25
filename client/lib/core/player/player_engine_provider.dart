import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:path/path.dart' as p;

import '../backend/backend_controller.dart';
import 'media_kit_player_engine.dart';
import 'player_engine.dart';

/// 每次打开播放页创建独立引擎，避免多个页面共用一份 mpv 实例。
typedef PlayerEngineFactory = PlayerEngine Function();

final Provider<PlayerEngineFactory> playerEngineFactoryProvider =
    Provider<PlayerEngineFactory>((ref) {
      // 只读取路径，不会启动后端进程。
      final paths = ref.watch(backendServiceProvider).paths;
      return () => MediaKitPlayerEngine(
        shaderDirectory: p.join(paths.dataDir, 'shaders'),
      );
    });
