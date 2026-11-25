import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:path/path.dart' as p;

import '../../core/backend/backend_boot_state.dart';
import '../../core/backend/backend_controller.dart';
import '../../core/platform/external_links.dart';
import '../../design/tokens.dart';
import '../shared/brand_header.dart';

/// 后端启动失败时的兜底页。
///
/// 正常启动不再经过这里：首帧直接进入工作区，页面各自显示加载态。
/// 只有本地服务确实起不来、所有依赖后端的页面都无法使用时，才整体退回本页，
/// 并给出可读原因、日志位置和重试入口，不展示端口、进程号等技术细节。
class BootScreen extends ConsumerWidget {
  const BootScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = ref.watch(backendBootProvider);
    return Scaffold(
      body: SafeArea(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            const Padding(
              padding: EdgeInsets.fromLTRB(40, 18, 40, 18),
              child: BrandHeader(),
            ),
            Divider(
              height: 1,
              thickness: 1,
              color: Theme.of(context).extension<NexusColors>()!.hairline,
            ),
            Expanded(
              child: state.hasFailed
                  ? _FailureView(state: state)
                  : const _PreparingView(),
            ),
          ],
        ),
      ),
    );
  }
}

/// 既不是失败也没有内容可展示时的过渡态；正常流程下不会被看到。
class _PreparingView extends StatelessWidget {
  const _PreparingView();

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          SizedBox(
            width: 18,
            height: 18,
            child: CircularProgressIndicator(
              strokeWidth: 1.8,
              color: colors.accent.withValues(alpha: 0.7),
            ),
          ),
          const SizedBox(height: 14),
          Text('正在准备本地服务', style: textTheme.titleSmall),
        ],
      ),
    );
  }
}

/// 失败态：说清“发生了什么、数据还在、下一步做什么”，不把堆栈甩给用户。
class _FailureView extends ConsumerWidget {
  const _FailureView({required this.state});

  final BackendBootState state;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return SingleChildScrollView(
      padding: const EdgeInsets.fromLTRB(40, 56, 40, 48),
      child: Align(
        alignment: Alignment.topCenter,
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 620),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                '内容没有加载出来',
                style: textTheme.displaySmall?.copyWith(color: colors.danger),
              ),
              const SizedBox(height: 12),
              Text(
                '本地服务没有正常启动。收藏和观看记录都保存在本机，重试不会丢失。',
                style: textTheme.bodyMedium,
              ),
              if (state.message.isNotEmpty) ...<Widget>[
                const SizedBox(height: 14),
                Text(
                  state.message,
                  style: textTheme.titleMedium?.copyWith(color: colors.ink),
                ),
              ],
              const SizedBox(height: 24),
              Row(
                children: <Widget>[
                  FilledButton(
                    onPressed: () =>
                        ref.read(backendBootProvider.notifier).boot(),
                    style: FilledButton.styleFrom(
                      backgroundColor: colors.accent,
                      foregroundColor: colors.onAccent,
                      shape: const RoundedRectangleBorder(
                        borderRadius: NexusRadii.md,
                      ),
                      padding: const EdgeInsets.symmetric(
                        horizontal: 22,
                        vertical: 14,
                      ),
                    ),
                    child: const Text('重试'),
                  ),
                  const SizedBox(width: 12),
                  OutlinedButton(
                    onPressed: () => _openLogFolder(context),
                    style: OutlinedButton.styleFrom(
                      foregroundColor: colors.accent,
                      side: BorderSide(color: colors.hairline),
                      shape: const RoundedRectangleBorder(
                        borderRadius: NexusRadii.md,
                      ),
                      padding: const EdgeInsets.symmetric(
                        horizontal: 18,
                        vertical: 14,
                      ),
                    ),
                    child: const Text('打开日志目录'),
                  ),
                  const SizedBox(width: 12),
                  TextButton(
                    onPressed: () => _copyDiagnostics(context),
                    style: TextButton.styleFrom(
                      foregroundColor: colors.muted,
                      padding: const EdgeInsets.symmetric(
                        horizontal: 12,
                        vertical: 14,
                      ),
                    ),
                    child: const Text('复制诊断信息'),
                  ),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }

  Future<void> _openLogFolder(BuildContext context) async {
    final logPath = state.logPath;
    if (logPath == null) {
      return;
    }
    final opened = await openDirectory(p.dirname(logPath));
    if (!opened && context.mounted) {
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(const SnackBar(content: Text('日志目录还不存在，请先重试一次。')));
    }
  }

  Future<void> _copyDiagnostics(BuildContext context) async {
    final buffer = StringBuffer()
      ..writeln('NexusSearch 启动诊断')
      ..writeln('时间：${DateTime.now().toIso8601String()}')
      ..writeln('阶段：${state.phase.name}')
      ..writeln('提示：${state.message}');
    if (state.detail != null && state.detail!.trim().isNotEmpty) {
      buffer
        ..writeln('详情：')
        ..writeln(state.detail);
    }
    if (state.logPath != null) {
      buffer.writeln('日志：${state.logPath}');
    }
    await Clipboard.setData(ClipboardData(text: buffer.toString()));
    if (!context.mounted) {
      return;
    }
    ScaffoldMessenger.of(
      context,
    ).showSnackBar(const SnackBar(content: Text('诊断信息已复制，可以直接粘贴到反馈里。')));
  }
}
