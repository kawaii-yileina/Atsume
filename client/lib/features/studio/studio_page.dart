import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../design/tokens.dart';
import '../shared/site_top_bar.dart';
import 'controller/studio_controller.dart';
import 'data/studio_repository.dart';
import 'model/studio_models.dart';
import 'widgets/domain_bridge.dart';
import 'widgets/studio_compose.dart';
import 'widgets/studio_models_panel.dart';
import 'widgets/studio_revisions.dart';
import 'widgets/studio_sources.dart';
import 'widgets/studio_tasks.dart';

/// 开发期直达分区：`--studio-section=sources` 可直接打开脚本源，方便截图走查。
final Provider<StudioSection> studioInitialSectionProvider =
    Provider<StudioSection>((ref) => StudioSection.compose);

/// 脚本工坊：把新领域接进 Atsume 的地方。
///
/// 页面按「接入 → 任务 → 待启用 → 脚本源 → 模型与凭据」组织，
/// 用户不需要理解脚本存储、注册表或流水线阶段，也能看懂每一步在做什么。
class StudioPage extends ConsumerStatefulWidget {
  const StudioPage({super.key, this.onNavigate});

  final ValueChanged<SiteSection>? onNavigate;

  @override
  ConsumerState<StudioPage> createState() => _StudioPageState();
}

class _StudioPageState extends ConsumerState<StudioPage> {
  late final StudioController _controller;

  @override
  void initState() {
    super.initState();
    _controller = StudioController(
      repository: ref.read(studioRepositoryProvider),
    );
    final initial = ref.read(studioInitialSectionProvider);
    if (initial != StudioSection.compose) {
      _controller.switchSection(initial);
    }
    unawaited(_controller.initialize());
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: Column(
        children: <Widget>[
          SiteTopBar(active: SiteSection.studio, onNavigate: widget.onNavigate),
          Expanded(
            child: ListenableBuilder(
              listenable: _controller,
              builder: (context, _) => _buildBody(context),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildBody(BuildContext context) {
    return SingleChildScrollView(
      padding: const EdgeInsets.fromLTRB(40, 26, 40, 60),
      child: Align(
        alignment: Alignment.topCenter,
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 1400),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              DomainBridge(controller: _controller),
              const SizedBox(height: 26),
              LayoutBuilder(
                builder: (context, constraints) {
                  if (constraints.maxWidth < 940) {
                    return Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        _CompactRail(controller: _controller),
                        const SizedBox(height: 26),
                        _buildSection(context),
                      ],
                    );
                  }
                  return Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      SizedBox(
                        width: 176,
                        child: _Rail(controller: _controller),
                      ),
                      const SizedBox(width: 44),
                      Expanded(child: _buildSection(context)),
                    ],
                  );
                },
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildSection(BuildContext context) {
    return switch (_controller.section) {
      StudioSection.compose => Align(
        alignment: Alignment.topLeft,
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 920),
          child: StudioComposeSection(controller: _controller),
        ),
      ),
      StudioSection.tasks => StudioTasksSection(controller: _controller),
      StudioSection.revisions => StudioRevisionsSection(
        controller: _controller,
      ),
      StudioSection.sources => StudioSourcesSection(controller: _controller),
      StudioSection.models => StudioModelsSection(controller: _controller),
    };
  }
}

class _Rail extends StatelessWidget {
  const _Rail({required this.controller});

  final StudioController controller;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Text('脚本工坊', style: textTheme.labelSmall),
        const SizedBox(height: 8),
        for (final item in StudioSection.values)
          Padding(
            padding: const EdgeInsets.only(bottom: 2),
            child: InkWell(
              onTap: () => controller.switchSection(item),
              hoverColor: colors.hairline.withValues(alpha: 0.45),
              borderRadius: AtsumeRadii.md,
              child: AnimatedContainer(
                duration: AtsumeDurations.fast,
                width: double.infinity,
                padding: const EdgeInsets.symmetric(
                  horizontal: 10,
                  vertical: 8,
                ),
                decoration: BoxDecoration(
                  color: item == controller.section
                      ? colors.accent.withValues(alpha: 0.10)
                      : Colors.transparent,
                  borderRadius: AtsumeRadii.md,
                ),
                child: Row(
                  children: <Widget>[
                    Expanded(
                      child: Text(
                        item.label,
                        style: textTheme.bodyMedium?.copyWith(
                          fontSize: 12.5,
                          color: item == controller.section
                              ? colors.accent
                              : colors.muted,
                        ),
                      ),
                    ),
                    if (item == StudioSection.revisions &&
                        controller.pendingRevisions.isNotEmpty)
                      Text(
                        '${controller.pendingRevisions.length}',
                        style: textTheme.labelSmall?.copyWith(
                          fontSize: 10,
                          color: colors.accent,
                        ),
                      ),
                  ],
                ),
              ),
            ),
          ),
        const SizedBox(height: 22),
        Container(height: 1, color: colors.hairline),
        const SizedBox(height: 16),
        Text(
          '保存后立即生效，无需重启。\n'
          'AI 生成的脚本需你确认启用。',
          style: textTheme.bodySmall?.copyWith(fontSize: 11.5),
        ),
      ],
    );
  }
}

/// 窄窗口把左侧分区折成一行横向胶囊，避免挤压正文。
class _CompactRail extends StatelessWidget {
  const _CompactRail({required this.controller});

  final StudioController controller;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return SingleChildScrollView(
      scrollDirection: Axis.horizontal,
      child: Row(
        children: <Widget>[
          for (final item in StudioSection.values)
            Padding(
              padding: const EdgeInsets.only(right: 8),
              child: InkWell(
                onTap: () => controller.switchSection(item),
                borderRadius: AtsumeRadii.pill,
                child: Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 14,
                    vertical: 7,
                  ),
                  decoration: BoxDecoration(
                    color: item == controller.section
                        ? colors.accent
                        : Colors.transparent,
                    border: Border.all(
                      color: item == controller.section
                          ? colors.accent
                          : colors.hairline,
                    ),
                    borderRadius: AtsumeRadii.pill,
                  ),
                  child: Text(
                    item == StudioSection.revisions &&
                            controller.pendingRevisions.isNotEmpty
                        ? '${item.label} ${controller.pendingRevisions.length}'
                        : item.label,
                    style: textTheme.bodySmall?.copyWith(
                      fontSize: 12.5,
                      color: item == controller.section
                          ? colors.onAccent
                          : colors.ink,
                    ),
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}
