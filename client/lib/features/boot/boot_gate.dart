import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/backend/backend_controller.dart';
import '../../core/diagnostics/startup_timeline.dart';
import '../../core/settings/app_settings.dart';
import '../../design/atsume_toast.dart';
import '../../design/tokens.dart';
import '../boot/boot_screen.dart';
import '../shared/app_workspace.dart';
import '../shared/site_top_bar.dart';

/// 启动入口：首帧直接进入工作区，本地服务继续在后台启动。
///
/// 不等待后端健康检查就切换页面：各页面自己的接口请求会先等待服务就绪，
/// 启动窗口表现为正常的加载状态；只有后端确实启动失败时才退回故障页，
/// 避免整个应用看似可用却处处报错。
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
      // 设置文件损坏时已经回落到默认值，这里补一次可见提示，
      // 否则用户只会发现下载目录、代理设置莫名恢复默认。
      final warning = ref.read(appSettingsProvider).loadWarning;
      if (!mounted || warning == null) {
        return;
      }
      AtsumeToast.show(context, warning, tone: AtsumeToastTone.warning);
    });
  }

  @override
  Widget build(BuildContext context) {
    final failed = ref.watch(
      backendBootProvider.select((state) => state.hasFailed),
    );

    return AnimatedSwitcher(
      duration: AtsumeDurations.base,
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
