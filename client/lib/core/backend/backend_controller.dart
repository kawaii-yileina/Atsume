import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'backend_boot_state.dart';
import 'backend_exception.dart';
import 'backend_paths.dart';
import 'backend_service.dart';
import 'local_api_client.dart';
import '../logging/app_logger.dart';
import '../settings/app_settings.dart';

/// 全局唯一的后端进程管理对象。
///
/// Provider 销毁时再停一次，兜住页面被替换但应用没退出的情况。
final Provider<BackendService> backendServiceProvider =
    Provider<BackendService>((ref) {
      final settings = ref.read(appSettingsProvider);
      final service = BackendService(
        paths: BackendPaths.resolve(),
        networkEnvironment: settings.networkEnvironment,
      );
      ref.onDispose(() {
        unawaited(service.dispose());
      });
      return service;
    });

/// 数据层统一使用的本地接口客户端。
///
/// 端口在每次请求时从后端进程读取，避免启动期端口回退后仍指向旧端口；
/// 首次请求前还会等待服务就绪，启动窗口内的页面表现为正常的加载状态。
final Provider<LocalApiClient> localApiClientProvider = Provider<LocalApiClient>(
  (ref) {
    final service = ref.watch(backendServiceProvider);
    final boot = ref.watch(backendBootProvider.notifier);
    return LocalApiClient(backend: service, ensureReady: boot.ensureReady);
  },
);

final NotifierProvider<BackendBootController, BackendBootState>
backendBootProvider = NotifierProvider<BackendBootController, BackendBootState>(
  BackendBootController.new,
);

/// 驱动启动流程并把过程翻译成 UI 状态。
class BackendBootController extends Notifier<BackendBootState> {
  StreamSubscription<int>? _exitSubscription;
  Future<void>? _bootFuture;

  @override
  BackendBootState build() => const BackendBootState();

  /// 等待本地服务就绪。
  ///
  /// 并发调用共享同一次启动流程：主进程、发现页、搜索页几乎同时发起请求，
  /// 不能因此拉起多个 Java 进程，也不该各自轮询端口。
  Future<void> boot() {
    if (state.isReady) {
      return Future<void>.value();
    }
    final inFlight = _bootFuture;
    if (inFlight != null) {
      return inFlight;
    }
    final future = _start();
    _bootFuture = future;
    return future;
  }

  /// 数据层等待入口：启动失败时抛出带原因的异常，由页面展示可理解的中文提示。
  Future<void> ensureReady() async {
    await boot();
    final current = state;
    if (current.hasFailed) {
      throw BackendException(current.message, detail: current.detail);
    }
  }

  Future<void> _start() async {
    await _exitSubscription?.cancel();
    _exitSubscription = null;
    final service = ref.read(backendServiceProvider);
    final paths = service.paths;
    final startedAt = DateTime.now();

    state = BackendBootState(
      phase: BackendPhase.preparing,
      message: '正在定位 Java 与后端程序',
      port: paths.port,
      dataDir: paths.dataDir,
      logPath: paths.logPath,
    );

    try {
      state = state.copyWith(
        phase: BackendPhase.launching,
        message: '正在启动本地服务',
      );
      final reused = await service.launch();

      if (!ref.mounted) {
        return;
      }
      state = state.copyWith(
        phase: BackendPhase.waiting,
        message: reused ? '正在连接已在运行的服务' : '正在等待接口就绪',
      );

      await service.waitUntilReady(
        onTick: (elapsed) {
          if (!ref.mounted) {
            return;
          }
          state = state.copyWith(
            elapsed: elapsed,
            message: '正在等待接口就绪 · ${elapsed.inSeconds} 秒',
          );
        },
      );

      if (!ref.mounted) {
        return;
      }
      state = state.copyWith(
        phase: BackendPhase.ready,
        message: '本地服务已就绪',
        elapsed: DateTime.now().difference(startedAt),
      );

      // 就绪后的崩溃不会再走 waitUntilReady，必须单独监听进程退出。
      _exitSubscription = service.exits.listen((code) {
        if (!ref.mounted) {
          return;
        }
        AppLogger.instance.error('本地服务运行期退出，代码 $code');
        state = state.copyWith(
          phase: BackendPhase.failed,
          message: '本地服务已停止',
          detail: service.lastOutput.isEmpty ? null : service.lastOutput,
        );
        // 允许用户点重试重新拉起，而不是一直复用已经完成的那次启动。
        _bootFuture = null;
      });
    } on BackendException catch (error) {
      _bootFuture = null;
      AppLogger.instance.warn(
        '后端启动失败：${error.message}',
        error: error.detail,
      );
      if (!ref.mounted) {
        return;
      }
      state = state.copyWith(
        phase: BackendPhase.failed,
        message: error.message,
        detail: error.detail,
      );
    } catch (error, stackTrace) {
      _bootFuture = null;
      AppLogger.instance.error(
        '启动本地服务时出现未预期的错误',
        error: error,
        stackTrace: stackTrace,
      );
      if (!ref.mounted) {
        return;
      }
      state = state.copyWith(
        phase: BackendPhase.failed,
        message: '启动本地服务时出现未预期的错误',
        detail: error.toString(),
      );
    }
  }

  /// 应用退出前调用，确保不留下 javaw 进程。
  Future<void> shutdown() async {
    await _exitSubscription?.cancel();
    _exitSubscription = null;
    await ref.read(backendServiceProvider).stop();
  }
}
