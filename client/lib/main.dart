import 'dart:async';
import 'dart:io';
import 'dart:ui' show PlatformDispatcher;

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:path/path.dart' as p;
import 'package:window_manager/window_manager.dart';

import 'app/atsume_app.dart';
import 'core/backend/backend_controller.dart';
import 'core/backend/backend_paths.dart';
import 'core/backend/local_api_auth.dart';
import 'core/diagnostics/startup_timeline.dart';
import 'core/instance/single_instance.dart';
import 'core/logging/app_logger.dart';
import 'core/player/player_engine.dart';
import 'core/settings/app_settings.dart';
import 'features/discover/controller/discover_controller.dart';
import 'features/player/dev/dev_playback_session.dart';
import 'features/player/theater_page.dart';
import 'features/player/controller/theater_chrome_controller.dart';
import 'features/probe/player_probe_page.dart';
import 'features/shared/site_top_bar.dart';
import 'features/studio/model/studio_models.dart';
import 'features/studio/studio_page.dart';

/// 保持单实例守卫存活到进程结束；进程退出时系统会释放文件锁和回环端口。
SingleInstanceGuard? _instanceGuard;

Future<void> main(List<String> arguments) async {
  StartupTimeline.mark('Dart 入口');
  WidgetsFlutterBinding.ensureInitialized();
  final paths = BackendPaths.resolve();
  // 令牌必须在任何网络请求之前生成：后端启动参数、接口请求和图片下载都要用它。
  LocalApiAuth.ensureToken();
  final logger = AppLogger.instance;
  logger.init(logDirectory: p.join(paths.dataDir, 'logs'));
  StartupTimeline.mark('日志就绪');
  logger.info(
    '应用启动 pid=$pid，系统=${Platform.operatingSystem} '
    '${Platform.operatingSystemVersion}',
  );
  logger.info('数据目录：${paths.dataDir}');

  // 未捕获异常必须落盘，否则用户只看到窗口消失，没有任何可排查的线索。
  FlutterError.onError = (details) {
    logger.error(
      '未处理的 Flutter 异常：${details.exceptionAsString()}',
      error: details.exception,
      stackTrace: details.stack,
    );
    FlutterError.presentError(details);
  };
  PlatformDispatcher.instance.onError = (error, stackTrace) {
    logger.error('未处理的异步异常', error: error, stackTrace: stackTrace);
    // 返回 false 保留框架默认处理，不把异常静默吞掉。
    return false;
  };

  // 单实例：第二次启动只负责把已有窗口叫到前面，然后退出。
  // 必须排在数据迁移之前，否则两个进程会同时向目标目录复制同一个数据库。
  _instanceGuard = await SingleInstanceGuard.acquire(
    dataDir: paths.dataDir,
    onActivate: _focusExistingWindow,
  );
  if (_instanceGuard == null) {
    // Flutter 引擎初始化后，main 返回并不会自动结束进程；这里显式退出。
    await AppLogger.instance.flush();
    exit(0);
  }
  StartupTimeline.mark('单实例检查完成');

  // 先读设置并应用代理，再进行任何图片/网络请求。
  final settings = AppSettingsController(dataDir: paths.dataDir);
  await settings.load();
  StartupTimeline.mark('设置加载完成');
  // 播放内核采用懒初始化：首帧渲染后再由 MediaKitPlayerEngine 加载 libmpv。
  // 同步初始化会阻塞平台线程，窗口只剩白屏。

  final probeMode = arguments.contains('--probe');
  final theaterMode = arguments.contains('--theater');
  final galleryMode = arguments.contains('--gallery');
  final mineMode = arguments.contains('--mine');
  final studioMode = arguments.contains('--studio');
  final studioSection = switch (_argumentValue(arguments, 'studio-section')) {
    'tasks' => StudioSection.tasks,
    'revisions' => StudioSection.revisions,
    'sources' => StudioSection.sources,
    'models' => StudioSection.models,
    _ => StudioSection.compose,
  };
  final initialUrl = _argumentValue(arguments, 'url');
  final initialReferer = _argumentValue(arguments, 'referer');
  final pauseAtSeconds = double.tryParse(
    _argumentValue(arguments, 'pause-at') ?? '',
  );
  final pauseAt = pauseAtSeconds == null
      ? null
      : Duration(milliseconds: (pauseAtSeconds * 1000).round());
  final initialShaderQuality = switch (_argumentValue(
    arguments,
    'shader-quality',
  )) {
    'off' => ShaderQuality.off,
    'light' => ShaderQuality.light,
    'high' => ShaderQuality.high,
    'rtx' => ShaderQuality.rtxVsr,
    _ => ShaderQuality.balanced,
  };
  final initialShaderStyle = _argumentValue(arguments, 'shader-style') == 'live'
      ? ShaderStyle.liveAction
      : ShaderStyle.anime;
  final discoverArgument = _argumentValue(arguments, 'discover');
  final initialDiscoverType = discoverArgument == 'drama'
      ? DiscoverContentType.drama
      : DiscoverContentType.anime;
  // 默认落在「本季热门」：榜单几天才变一次，启动时可以直接用上次的快照占住首屏。
  final initialDiscoverSection = switch (discoverArgument) {
    'archive' => DiscoverFeedSection.archive,
    'today' => DiscoverFeedSection.today,
    _ => null,
  };

  // 开发期直达入口：
  //   --probe   媒体内核验证页
  //   --theater 剧场页（使用本地测试片源）
  //   --gallery 启动后直接进入图库，用于截图和走查
  //   --mine    启动后直接进入「我的」，用于截图和走查
  //   --studio  启动后直接进入「脚本工坊」，用于截图和走查
  //   --discover=drama / archive  直达发现页的影视或往季番剧
  Widget? home;
  if (probeMode) {
    home = PlayerProbePage(
      initialUrl: initialUrl,
      initialReferer: initialReferer,
      autoPlay: initialUrl != null,
      autoEnableShader: arguments.contains('--shader'),
      initialShaderQuality: initialShaderQuality,
      initialShaderStyle: initialShaderStyle,
      autoScreenshot: arguments.contains('--screenshot'),
      cycleSeconds: _cycleSeconds(arguments),
      pauseAt: pauseAt,
    );
  } else if (theaterMode) {
    home = TheaterPage(
      session: buildDevPlaybackSession(
        url: initialUrl,
        referer: initialReferer,
        bangumiId:
            int.tryParse(_argumentValue(arguments, 'bangumi-id') ?? '') ?? 0,
        airDate: _argumentValue(arguments, 'air-date') ?? '',
      ),
      initialPanel: switch (_argumentValue(arguments, 'panel')) {
        'settings' => TheaterPanel.settings,
        'episodes' => TheaterPanel.episodes,
        _ => null,
      },
    );
  }

  final container = ProviderContainer(
    overrides: [
      appSettingsProvider.overrideWith((ref) => settings),
      discoverInitialContentTypeProvider.overrideWithValue(initialDiscoverType),
      if (initialDiscoverSection != null)
        discoverInitialSectionProvider.overrideWithValue(
          initialDiscoverSection,
        ),
      if (studioSection != StudioSection.compose)
        studioInitialSectionProvider.overrideWithValue(studioSection),
    ],
  );

  // 后端是独立进程，启动越早越好：这里只发起不等待，首帧完全不依赖它。
  // 页面的接口请求会先等本地服务就绪，因此不会出现“启动窗口内连接失败”的错误。
  unawaited(container.read(backendBootProvider.notifier).boot());

  StartupTimeline.mark('进入 runApp');
  WidgetsBinding.instance.addPostFrameCallback((_) {
    StartupTimeline.mark('首帧渲染完成');
  });
  runApp(
    UncontrolledProviderScope(
      container: container,
      child: AtsumeApp(
        home: home,
        initialSection: studioMode
            ? SiteSection.studio
            : mineMode
            ? SiteSection.mine
            : galleryMode
            ? SiteSection.gallery
            : SiteSection.discover,
      ),
    ),
  );
}

/// 把已有窗口叫到前台。
///
/// window_manager 0.7 基于 nativeapi，直接操作当前窗口即可，
/// 不需要再做 `ensureInitialized`。
Future<void> _focusExistingWindow() async {
  try {
    final window = WindowManager.instance.getCurrent();
    if (window == null) {
      return;
    }
    window.show();
    window.focus();
    AppLogger.instance.info('收到第二次启动请求，已聚焦现有窗口');
  } catch (error) {
    // 聚焦失败不影响已有实例继续使用，记录后继续。
    AppLogger.instance.warn('聚焦已有窗口失败', error: error);
  }
}

String? _argumentValue(List<String> arguments, String name) {
  final prefix = '--$name=';
  for (final argument in arguments) {
    if (argument.startsWith(prefix)) {
      return argument.substring(prefix.length);
    }
  }
  return null;
}

/// 回归入口 `--cycle[=秒数]`：缺省 3 秒轮换一次预设片源。
int _cycleSeconds(List<String> arguments) {
  if (!arguments.any(
    (argument) => argument == '--cycle' || argument.startsWith('--cycle='),
  )) {
    return 0;
  }
  final raw = _argumentValue(arguments, 'cycle');
  final parsed = int.tryParse(raw ?? '');
  return (parsed == null || parsed < 1) ? 3 : parsed;
}
