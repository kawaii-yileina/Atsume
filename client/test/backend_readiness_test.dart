import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/backend/backend_boot_state.dart';
import 'package:nexus_desktop/core/backend/backend_controller.dart';
import 'package:nexus_desktop/core/backend/backend_exception.dart';
import 'package:nexus_desktop/core/backend/backend_paths.dart';
import 'package:nexus_desktop/core/backend/backend_service.dart';
import 'package:nexus_desktop/core/backend/local_api_client.dart';
import 'package:nexus_desktop/core/backend/local_api_exception.dart';

/// 启动窗口内接口必须等待本地服务，而不是把连接失败直接抛给页面。
void main() {
  test('服务未就绪时请求保持等待，不提前连接', () async {
    final gate = Completer<void>();
    final client = LocalApiClient(port: 9, ensureReady: () => gate.future);
    var finished = false;

    final future = client
        .request('GET', '/health')
        .whenComplete(() => finished = true);
    await Future<void>.delayed(const Duration(milliseconds: 30));

    expect(finished, isFalse, reason: '就绪前不应发起请求');
    gate.complete();
    // 端口 9 上没有服务，因此最终以可读的连接错误结束，证明请求已经放行。
    await expectLater(future, throwsA(isA<CatalogException>()));
  });

  test('启动失败时给出可读提示，而不是原始连接错误', () async {
    final client = LocalApiClient(
      port: 9,
      ensureReady: () async => throw const BackendException(
        '找不到 Java 运行时',
        detail: '期望路径：D:/runtime/bin/javaw.exe',
      ),
    );

    await expectLater(
      client.request('GET', '/health'),
      throwsA(
        isA<CatalogException>()
            .having((error) => error.message, 'message', '本地服务没有启动成功')
            .having(
              (error) => error.detail,
              'detail',
              '期望路径：D:/runtime/bin/javaw.exe',
            ),
      ),
    );
  });

  test('端口在请求时读取，后端回退端口后不会指向旧地址', () {
    final backend = _MutablePortBackend(
      const BackendPaths(
        dataDir: 'D:/NexusSearch/nexus-data',
        jarPath: 'D:/NexusSearch/backend/nexus-search.jar',
        javaPath: 'D:/NexusSearch/runtime/bin/javaw.exe',
        port: 17890,
      ),
    );
    final client = LocalApiClient(backend: backend);

    expect(client.uri('/health').port, 17890);
    backend.currentPort = 17999;
    expect(client.uri('/health').port, 17999);
  });

  test('并发等待共享同一次启动，不会拉起多个后端进程', () async {
    final service = _CountingBackendService(
      const BackendPaths(
        dataDir: 'D:/NexusSearch/nexus-data',
        jarPath: 'D:/NexusSearch/backend/nexus-search.jar',
        javaPath: 'D:/NexusSearch/runtime/bin/javaw.exe',
        port: 17890,
      ),
    );
    final container = ProviderContainer(
      overrides: [backendServiceProvider.overrideWithValue(service)],
    );
    addTearDown(container.dispose);

    final controller = container.read(backendBootProvider.notifier);
    await Future.wait<void>(<Future<void>>[
      controller.boot(),
      controller.boot(),
      controller.ensureReady(),
    ]);

    expect(service.launchCount, 1);
    expect(container.read(backendBootProvider).phase, BackendPhase.ready);
  });

  test('启动失败后重试会重新发起，而不是复用失败结果', () async {
    final service = _CountingBackendService(
      const BackendPaths(
        dataDir: 'D:/NexusSearch/nexus-data',
        jarPath: 'D:/NexusSearch/backend/nexus-search.jar',
        javaPath: 'D:/NexusSearch/runtime/bin/javaw.exe',
        port: 17890,
      ),
      failFirst: true,
    );
    final container = ProviderContainer(
      overrides: [backendServiceProvider.overrideWithValue(service)],
    );
    addTearDown(container.dispose);

    final controller = container.read(backendBootProvider.notifier);
    await expectLater(controller.ensureReady(), throwsA(isA<BackendException>()));
    expect(container.read(backendBootProvider).phase, BackendPhase.failed);

    await controller.ensureReady();
    expect(service.launchCount, 2);
    expect(container.read(backendBootProvider).phase, BackendPhase.ready);
  });
}

/// 可修改端口的假后端，用来验证客户端不会缓存启动前的端口。
class _MutablePortBackend extends BackendService {
  _MutablePortBackend(BackendPaths paths) : super(paths: paths);

  int currentPort = 17890;

  @override
  int get port => currentPort;
}

/// 统计启动次数、可模拟首次失败的假后端。
class _CountingBackendService extends BackendService {
  _CountingBackendService(BackendPaths paths, {this.failFirst = false})
    : super(paths: paths);

  final bool failFirst;
  int launchCount = 0;

  @override
  Future<bool> launch() async {
    launchCount++;
    if (failFirst && launchCount == 1) {
      throw const BackendException('本次故意失败');
    }
    return false;
  }

  @override
  Future<void> waitUntilReady({
    Duration timeout = const Duration(seconds: 90),
    void Function(Duration elapsed)? onTick,
  }) async {}

  @override
  Future<void> stop() async {}

  @override
  Future<void> dispose() async {}
}
