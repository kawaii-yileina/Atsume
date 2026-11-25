import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/backend/backend_boot_state.dart';

void main() {
  test('copyWith 可以清空失败详情', () {
    const failed = BackendBootState(
      phase: BackendPhase.failed,
      message: '启动失败',
      detail: '端口被占用',
    );

    expect(failed.copyWith(detail: null).detail, isNull);
    expect(failed.copyWith(phase: BackendPhase.ready).detail, '端口被占用');
  });

  test('忙碌与就绪状态互斥', () {
    expect(
      const BackendBootState(phase: BackendPhase.preparing).isBusy,
      isTrue,
    );
    expect(const BackendBootState(phase: BackendPhase.waiting).isBusy, isTrue);
    expect(const BackendBootState(phase: BackendPhase.ready).isBusy, isFalse);
    expect(const BackendBootState(phase: BackendPhase.ready).isReady, isTrue);
    expect(
      const BackendBootState(phase: BackendPhase.failed).hasFailed,
      isTrue,
    );
  });
}
