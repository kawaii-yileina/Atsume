import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/backend/backend_boot_state.dart';
import 'package:nexus_desktop/core/backend/backend_controller.dart';
import 'package:nexus_desktop/core/backend/backend_paths.dart';
import 'package:nexus_desktop/core/backend/backend_service.dart';

/// 后端在运行期退出时，界面必须从“就绪”回到可恢复的失败态。
void main() {
  late StreamController<int> exits;
  late _FakeBackendService service;
  late ProviderContainer container;

  setUp(() {
    exits = StreamController<int>.broadcast();
    service = _FakeBackendService(
      const BackendPaths(
        dataDir: 'D:/NexusSearch/nexus-data',
        jarPath: 'D:/NexusSearch/backend/nexus-search.jar',
        javaPath: 'D:/NexusSearch/runtime/bin/javaw.exe',
        port: 17890,
      ),
      exits,
    );
    container = ProviderContainer(
      overrides: [backendServiceProvider.overrideWithValue(service)],
    );
  });

  tearDown(() async {
    container.dispose();
    await exits.close();
  });

  test('运行期退出后进入 failed，并能重新启动', () async {
    final controller = container.read(backendBootProvider.notifier);
    await controller.boot();
    expect(container.read(backendBootProvider).phase, BackendPhase.ready);

    exits.add(1);
    await Future<void>.delayed(Duration.zero);

    final failed = container.read(backendBootProvider);
    expect(failed.phase, BackendPhase.failed);
    expect(failed.message, '本地服务已停止');

    // 失败态下再次启动应重新回到 ready，而不是被 isReady 挡住。
    await controller.boot();
    expect(container.read(backendBootProvider).phase, BackendPhase.ready);
  });
}

class _FakeBackendService extends BackendService {
  _FakeBackendService(BackendPaths paths, this._exits) : super(paths: paths);

  final StreamController<int> _exits;

  @override
  Stream<int> get exits => _exits.stream;

  @override
  int get port => paths.port;

  @override
  Future<bool> launch() async => false;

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
