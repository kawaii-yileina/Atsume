import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/backend/backend_controller.dart';
import '../../core/diagnostics/startup_timeline.dart';
import '../../design/tokens.dart';
import '../boot/boot_screen.dart';
import '../shared/app_workspace.dart';
import '../shared/site_top_bar.dart';

/// 启动入口：首帧直接进入工作区，本地服务继续在后台启动。
///
/// 之前要等后端健康检查通过才切换页面，用户会被启动页硬控数秒。
/// 现在各页面自己的接口请求会先等待服务就绪，启动窗口表现为正常的加载状态；
/// 只有后端确实启动失败时才退回故障页，避免整个应用看似可用却处处报错。
class BootGate extends ConsumerStatefulWidget {
  const BootGate({super.key, this.initialSection = SiteSection.discover});

  final SiteSection initialSection;

  @override
  ConsumerState<BootGate> createState() => _BootGateState();
}

class _BootGateState extends ConsumerState<BootGate> {
  @override
  void initState() {
    super.initState();
    // main 已经发起启动；这里再调用一次是幂等的，兜住单独嵌入 BootGate 的场景。
    unawaited(ref.read(backendBootProvider.notifier).boot());
    WidgetsBinding.instance.addPostFrameCallback((_) {
      StartupTimeline.mark('工作区首帧');
    });
  }

  @override
  Widget build(BuildContext context) {
    final failed = ref.watch(
      backendBootProvider.select((state) => state.hasFailed),
    );

    return AnimatedSwitcher(
      duration: NexusDurations.base,
      switchInCurve: Curves.easeOut,
      switchOutCurve: Curves.easeIn,
      child: failed
          ? const BootScreen(key: ValueKey<String>('boot'))
          : AppWorkspace(
              key: const ValueKey<String>('workspace'),
              initialSection: widget.initialSection,
            ),
    );
  }
}
