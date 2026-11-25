import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nexus_desktop/core/backend/backend_boot_state.dart';
import 'package:nexus_desktop/core/backend/backend_controller.dart';
import 'package:nexus_desktop/design/theme.dart';
import 'package:nexus_desktop/design/tokens.dart';
import 'package:nexus_desktop/features/boot/boot_screen.dart';

/// 正常启动不再经过启动页；它只在本地服务确实起不来时兜底。
void main() {
  Widget wrap(BackendBootState state) {
    return ProviderScope(
      overrides: [
        backendBootProvider.overrideWith(() => _FixedBootController(state)),
      ],
      child: MaterialApp(
        theme: buildNexusTheme(NexusPalette.light),
        home: const BootScreen(),
      ),
    );
  }

  testWidgets('失败态给出重试和日志入口，不暴露内部细节', (tester) async {
    await tester.pumpWidget(
      wrap(
        const BackendBootState(
          phase: BackendPhase.failed,
          message: '本地服务启动超时',
          detail: '日志尾部内容',
          logPath: r'D:\NexusSearch\nexus-data\logs\backend.log',
        ),
      ),
    );
    await tester.pump();

    expect(find.text('内容没有加载出来'), findsOneWidget);
    expect(find.text('重试'), findsOneWidget);
    expect(find.text('打开日志目录'), findsOneWidget);
    expect(find.text('复制诊断信息'), findsOneWidget);
    // 堆栈和路径默认不铺在页面上。
    expect(find.textContaining('日志尾部内容'), findsNothing);
    expect(find.textContaining('17890'), findsNothing);
  });

  testWidgets('没有失败时不显示错误文案', (tester) async {
    await tester.pumpWidget(
      wrap(const BackendBootState(phase: BackendPhase.launching)),
    );
    await tester.pump();

    expect(find.text('内容没有加载出来'), findsNothing);
    expect(find.text('正在准备本地服务'), findsOneWidget);
  });
}

class _FixedBootController extends BackendBootController {
  _FixedBootController(this._initialState);

  final BackendBootState _initialState;

  @override
  BackendBootState build() => _initialState;
}
