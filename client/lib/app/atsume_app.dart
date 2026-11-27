import 'dart:ui' show AppExitResponse;

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../core/backend/backend_controller.dart';
import '../design/theme.dart';
import '../design/tokens.dart';
import '../features/boot/boot_gate.dart';
import '../features/shared/site_top_bar.dart';

class AtsumeApp extends ConsumerStatefulWidget {
  const AtsumeApp({
    super.key,
    this.home,
    this.initialSection = SiteSection.discover,
  });

  /// 为空时走正常的启动流程；开发期可传入验证页直达。
  final Widget? home;

  /// 开发期直达某个工作区页面。
  final SiteSection initialSection;

  @override
  ConsumerState<AtsumeApp> createState() => _AtsumeAppState();
}

class _AtsumeAppState extends ConsumerState<AtsumeApp> {
  late final AppLifecycleListener _lifecycleListener;

  @override
  void initState() {
    super.initState();
    _lifecycleListener = AppLifecycleListener(
      onExitRequested: _handleExitRequested,
    );
  }

  /// 关窗时先停掉 javaw，再退出，避免留下后台进程。
  Future<AppExitResponse> _handleExitRequested() async {
    await ref.read(backendBootProvider.notifier).shutdown();
    return AppExitResponse.exit;
  }

  @override
  void dispose() {
    _lifecycleListener.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Atsume',
      debugShowCheckedModeBanner: false,
      // 第一版只启用浅色主题；深色色板已在 tokens.dart 预埋。
      theme: buildAtsumeTheme(AtsumePalette.light),
      home: widget.home ?? BootGate(initialSection: widget.initialSection),
    );
  }
}
