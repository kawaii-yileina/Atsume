import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../controller/studio_controller.dart';
import '../model/studio_models.dart';
import 'studio_common.dart';

/// 接入区：一句话 + 站点地址，交给 AI 生成脚本。
///
/// 修复模式复用同一个输入区，避免让用户在两个页面之间找“修脚本”的入口。
class StudioComposeSection extends StatefulWidget {
  const StudioComposeSection({super.key, required this.controller});

  final StudioController controller;

  @override
  State<StudioComposeSection> createState() => _StudioComposeSectionState();
}

class _StudioComposeSectionState extends State<StudioComposeSection> {
  final TextEditingController _requirement = TextEditingController();
  final TextEditingController _url = TextEditingController();
  final MenuController _sourceMenu = MenuController();
  ScriptDomain? _domain;
  String? _inlineError;

  StudioController get _controller => widget.controller;

  @override
  void initState() {
    super.initState();
    _domain = _controller.composeDomain;
    _restoreFixSource();
  }

  @override
  void didUpdateWidget(StudioComposeSection oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (_controller.composeMode == ComposeMode.fix) {
      _restoreFixSource();
    }
  }

  /// 从源码面板/脚本源发起修复时，把地址补进输入框；内置源没有站点地址就留空。
  void _restoreFixSource() {
    final source = _selectedSource;
    if (source != null && source.sourceUrl.isNotEmpty && _url.text.isEmpty) {
      _url.text = source.sourceUrl;
    }
  }

  StudioSource? get _selectedSource {
    final name = _controller.fixSourceName;
    if (name.isEmpty) {
      return null;
    }
    for (final source in _controller.sources) {
      if (source.scriptName == name) {
        return source;
      }
    }
    return null;
  }

  List<StudioSource> get _fixableSources =>
      _controller.sources.where((source) => source.active).toList();

  @override
  void dispose() {
    _requirement.dispose();
    _url.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    final mode = _controller.composeMode;
    final requirement = _requirement.text.trim();
    if (requirement.isEmpty) {
      setState(() => _inlineError = '先写一句想让 AI 抓什么，例如“按角色名搜索图集”。');
      return;
    }
    final source = _selectedSource;
    if (mode == ComposeMode.fix && source == null) {
      setState(() => _inlineError = '先选择一个要修复的源。');
      return;
    }
    final url = mode == ComposeMode.fix
        ? (source?.sourceUrl.isNotEmpty == true ? source!.sourceUrl : '')
        : _url.text.trim();
    if (mode == ComposeMode.create && !_looksLikeUrl(url)) {
      setState(() => _inlineError = '站点地址要完整，以 http:// 或 https:// 开头。');
      return;
    }
    setState(() => _inlineError = null);

    final typePrefix = mode == ComposeMode.create && _domain != null
        ? '内容类型：${_domain!.label}。\n'
        : '';
    final task = await _controller.submitTask(
      kind: mode == ComposeMode.fix ? 'FIX' : 'NEW',
      targetUrl: url,
      requirement: '$typePrefix$requirement',
      sourceScriptName: source?.scriptName ?? '',
    );
    if (!mounted) {
      return;
    }
    if (task == null) {
      setState(() => _inlineError = _controller.taskError ?? '提交失败，请稍后重试。');
      return;
    }
    _requirement.clear();
    if (mode == ComposeMode.create) {
      _url.clear();
    }
    showStudioMessage(context, '任务已提交：${task.taskNo}，AI 开始读取站点。');
  }

  bool _looksLikeUrl(String value) {
    final uri = Uri.tryParse(value);
    return uri != null &&
        (uri.scheme == 'http' || uri.scheme == 'https') &&
        uri.host.isNotEmpty;
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final mode = _controller.composeMode;
    final aiReady = _controller.aiAvailable;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        StudioSectionHeader(
          title: mode == ComposeMode.fix ? '修复一个源' : '接入新站点',
          subtitle: mode == ComposeMode.fix
              ? 'AI 会在现有脚本上修改，脚本名保持不变，不会多出一个源。'
              : '填站点地址，说明想抓什么。AI 会读取站点、生成脚本，完成后由你启用。',
        ),
        if (_controller.llmPhase == StudioPhase.ready && !aiReady) ...<Widget>[
          const SizedBox(height: 18),
          StudioCallout(
            title: 'AI 还没有可用模型',
            message:
                '接入和修复都需要模型。先填接口地址、模型名和 API Key，'
                '保存后立即生效。',
            actionLabel: '配置模型',
            onAction: () => _controller.switchSection(StudioSection.models),
          ),
        ],
        const SizedBox(height: 22),
        _ModeSwitch(mode: mode, onChanged: _controller.setComposeMode),
        const SizedBox(height: 18),
        if (mode == ComposeMode.fix) ...<Widget>[
          _label('要修复哪个源'),
          const SizedBox(height: 6),
          _SourcePicker(
            sources: _fixableSources,
            selected: _selectedSource,
            menu: _sourceMenu,
            onSelected: (source) {
              _controller.selectFixSource(source.scriptName);
              _url.text = source.sourceUrl;
            },
          ),
          const SizedBox(height: 16),
        ],
        _label('需要抓取什么内容'),
        const SizedBox(height: 6),
        TextField(
          controller: _requirement,
          maxLines: 5,
          minLines: 4,
          maxLength: 1000,
          style: textTheme.bodyMedium,
          decoration: InputDecoration(
            hintText: mode == ComposeMode.fix
                ? '哪里不对：搜不到结果、封面丢了、播放地址拿不到。也可以直接写“修好它”。'
                : '例如：cosplay 图集，要能按角色名搜索；或者：小说站，要能拿到目录和章节地址。',
            counterText: '',
            hintMaxLines: 3,
            contentPadding: const EdgeInsets.all(14),
          ),
        ),
        const SizedBox(height: 16),
        if (mode == ComposeMode.create) ...<Widget>[
          _label('站点地址'),
          const SizedBox(height: 6),
          TextField(
            controller: _url,
            style: textTheme.bodyMedium,
            decoration: const InputDecoration(
              hintText: 'https://example.com',
              contentPadding: EdgeInsets.symmetric(
                horizontal: 14,
                vertical: 14,
              ),
            ),
            onSubmitted: (_) => unawaited(_submit()),
          ),
          const SizedBox(height: 16),
          _label('内容类型（可选）'),
          const SizedBox(height: 8),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: <Widget>[
              for (final domain in ScriptDomain.values)
                _ChoiceChip(
                  label: domain.label,
                  selected: _domain == domain,
                  onTap: () => setState(
                    () => _domain = _domain == domain ? null : domain,
                  ),
                ),
            ],
          ),
        ] else if (_selectedSource != null) ...<Widget>[
          Container(
            width: double.infinity,
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 11),
            decoration: BoxDecoration(
              color: colors.panel,
              border: Border.all(color: colors.hairline),
              borderRadius: AtsumeRadii.md,
            ),
            child: Row(
              children: <Widget>[
                Expanded(
                  child: Text(
                    _selectedSource!.sourceUrl.isNotEmpty
                        ? _selectedSource!.sourceUrl
                        : '这个内置源没有记录站点地址，AI 会按脚本原文和脚本名继续修。',
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    style: textTheme.bodySmall?.copyWith(
                      fontFamily: _selectedSource!.sourceUrl.isNotEmpty
                          ? AtsumeFonts.mono
                          : null,
                      fontSize: 11.5,
                      color: colors.muted,
                    ),
                  ),
                ),
              ],
            ),
          ),
        ],
        if (_inlineError != null) ...<Widget>[
          const SizedBox(height: 12),
          Text(
            _inlineError!,
            style: textTheme.bodySmall?.copyWith(color: colors.danger),
          ),
        ],
        const SizedBox(height: 22),
        Row(
          children: <Widget>[
            FilledButton(
              onPressed: !aiReady || _controller.submitting
                  ? null
                  : () => unawaited(_submit()),
              style: FilledButton.styleFrom(
                backgroundColor: colors.accent,
                foregroundColor: colors.onAccent,
                padding: const EdgeInsets.symmetric(
                  horizontal: 24,
                  vertical: 17,
                ),
                minimumSize: Size.zero,
                tapTargetSize: MaterialTapTargetSize.shrinkWrap,
              ),
              child: Text(
                _controller.submitting
                    ? '正在提交…'
                    : mode == ComposeMode.fix
                    ? '让 AI 修复这个源'
                    : '让 AI 写脚本',
              ),
            ),
            const SizedBox(width: 14),
            Expanded(
              child: Text(
                aiReady ? '通常需要 1 到 3 分钟；期间可以离开这一页，任务在后台继续。' : '配置模型后才能提交任务。',
                style: textTheme.bodySmall?.copyWith(fontSize: 11.5),
              ),
            ),
          ],
        ),
        const SizedBox(height: 34),
        Container(height: 1, color: colors.hairline),
        const SizedBox(height: 22),
        Text('处理流程', style: textTheme.labelSmall),
        const SizedBox(height: 12),
        const _WorkflowSteps(),
        const SizedBox(height: 30),
        _ActiveTasksPreview(controller: _controller),
      ],
    );
  }

  Widget _label(String text) {
    return Text(
      text,
      style: Theme.of(context).textTheme.labelSmall
          ?.copyWith(letterSpacing: 1.1),
    );
  }
}

class _ModeSwitch extends StatelessWidget {
  const _ModeSwitch({required this.mode, required this.onChanged});

  final ComposeMode mode;
  final ValueChanged<ComposeMode> onChanged;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Row(
      children: <Widget>[
        for (final item in <(ComposeMode, String)>[
          (ComposeMode.create, '接入新站'),
          (ComposeMode.fix, '修复现有源'),
        ])
          Padding(
            padding: const EdgeInsets.only(right: 8),
            child: InkWell(
              onTap: () => onChanged(item.$1),
              borderRadius: AtsumeRadii.pill,
              child: AnimatedContainer(
                duration: AtsumeDurations.fast,
                padding: const EdgeInsets.symmetric(
                  horizontal: 16,
                  vertical: 7,
                ),
                decoration: BoxDecoration(
                  color: mode == item.$1 ? colors.accent : Colors.transparent,
                  border: Border.all(
                    color: mode == item.$1 ? colors.accent : colors.hairline,
                  ),
                  borderRadius: AtsumeRadii.pill,
                ),
                child: Text(
                  item.$2,
                  style: textTheme.bodySmall?.copyWith(
                    fontSize: 12.5,
                    color: mode == item.$1 ? colors.onAccent : colors.ink,
                  ),
                ),
              ),
            ),
          ),
      ],
    );
  }
}

class _ChoiceChip extends StatelessWidget {
  const _ChoiceChip({
    required this.label,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return InkWell(
      onTap: onTap,
      borderRadius: AtsumeRadii.pill,
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 13, vertical: 6),
        decoration: BoxDecoration(
          color: selected ? colors.accent.withValues(alpha: 0.10) : null,
          border: Border.all(color: selected ? colors.accent : colors.hairline),
          borderRadius: AtsumeRadii.pill,
        ),
        child: Text(
          label,
          style: textTheme.bodySmall?.copyWith(
            fontSize: 12.5,
            color: selected ? colors.accent : colors.ink,
          ),
        ),
      ),
    );
  }
}

class _SourcePicker extends StatelessWidget {
  const _SourcePicker({
    required this.sources,
    required this.selected,
    required this.menu,
    required this.onSelected,
  });

  final List<StudioSource> sources;
  final StudioSource? selected;
  final MenuController menu;
  final ValueChanged<StudioSource> onSelected;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return MenuAnchor(
      controller: menu,
      alignmentOffset: const Offset(0, 6),
      style: MenuStyle(
        backgroundColor: WidgetStatePropertyAll<Color>(colors.panel),
        elevation: const WidgetStatePropertyAll<double>(6),
        padding: const WidgetStatePropertyAll<EdgeInsets>(
          EdgeInsets.symmetric(vertical: 6),
        ),
        shape: const WidgetStatePropertyAll<OutlinedBorder>(
          RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
        ),
        side: WidgetStatePropertyAll<BorderSide>(
          BorderSide(color: colors.hairline),
        ),
      ),
      menuChildren: <Widget>[
        ConstrainedBox(
          constraints: const BoxConstraints(maxHeight: 320, minWidth: 360),
          child: SingleChildScrollView(
            primary: false,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                if (sources.isEmpty)
                  Padding(
                    padding: const EdgeInsets.all(14),
                    child: Text('还没有可修复的源，先接入一个。', style: textTheme.bodySmall),
                  ),
                for (final source in sources)
                  MenuItemButton(
                    onPressed: () => onSelected(source),
                    style: MenuItemButton.styleFrom(
                      foregroundColor: colors.ink,
                      padding: const EdgeInsets.symmetric(
                        horizontal: 14,
                        vertical: 6,
                      ),
                      minimumSize: const Size(360, 44),
                    ),
                    child: Row(
                      children: <Widget>[
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: <Widget>[
                              Text(
                                source.displayName,
                                style: textTheme.bodyMedium?.copyWith(
                                  fontSize: 13,
                                ),
                              ),
                              Text(
                                '${source.typeLabel} · ${source.scriptName}',
                                style: textTheme.labelSmall?.copyWith(
                                  fontSize: 10.5,
                                ),
                              ),
                            ],
                          ),
                        ),
                        if (source.scriptName == selected?.scriptName)
                          Icon(Icons.check, size: 15, color: colors.accent),
                      ],
                    ),
                  ),
              ],
            ),
          ),
        ),
      ],
      child: InkWell(
        onTap: () => menu.isOpen ? menu.close() : menu.open(),
        borderRadius: AtsumeRadii.md,
        child: Container(
          height: 44,
          padding: const EdgeInsets.symmetric(horizontal: 14),
          decoration: BoxDecoration(
            border: Border.all(color: colors.hairline),
            borderRadius: AtsumeRadii.md,
          ),
          child: Row(
            children: <Widget>[
              Expanded(
                child: Text(
                  selected == null
                      ? '选择一个要修复的源'
                      : '${selected!.displayName} · ${selected!.typeLabel}',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.bodyMedium?.copyWith(
                    fontSize: 13,
                    color: selected == null ? colors.muted : colors.ink,
                  ),
                ),
              ),
              Icon(Icons.keyboard_arrow_down, size: 18, color: colors.muted),
            ],
          ),
        ),
      ),
    );
  }
}

class _WorkflowSteps extends StatelessWidget {
  const _WorkflowSteps();

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    const steps = <(String, String)>[
      ('01', '读取站点'),
      ('02', '生成脚本'),
      ('03', '检查与安全审核'),
      ('04', '试运行，通过后由你启用'),
    ];

    return LayoutBuilder(
      builder: (context, constraints) {
        final narrow = constraints.maxWidth < 640;
        final width = narrow
            ? constraints.maxWidth
            : (constraints.maxWidth - 3 * 16) / 4;
        return Wrap(
          spacing: 16,
          runSpacing: 14,
          children: <Widget>[
            for (final step in steps)
              SizedBox(
                width: width,
                child: Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      step.$1,
                      style: textTheme.labelSmall?.copyWith(
                        fontFamily: AtsumeFonts.mono,
                        color: colors.strong,
                      ),
                    ),
                    const SizedBox(width: 10),
                    Expanded(
                      child: Text(
                        step.$2,
                        style: textTheme.bodySmall?.copyWith(fontSize: 12),
                      ),
                    ),
                  ],
                ),
              ),
          ],
        );
      },
    );
  }
}

/// 接入区底部只展示进行中的任务，避免和任务分区重复。
class _ActiveTasksPreview extends StatelessWidget {
  const _ActiveTasksPreview({required this.controller});

  final StudioController controller;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final active = controller.tasks.where((task) => task.running).toList();
    if (active.isEmpty) {
      return const SizedBox.shrink();
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Text('进行中的任务', style: textTheme.labelSmall),
            const Spacer(),
            TextButton(
              onPressed: () => controller.switchSection(StudioSection.tasks),
              style: TextButton.styleFrom(
                foregroundColor: colors.accent,
                minimumSize: Size.zero,
                tapTargetSize: MaterialTapTargetSize.shrinkWrap,
              ),
              child: const Text('查看全部'),
            ),
          ],
        ),
        const SizedBox(height: 6),
        for (final task in active)
          Container(
            padding: const EdgeInsets.symmetric(vertical: 10),
            decoration: BoxDecoration(
              border: Border(bottom: BorderSide(color: colors.hairline)),
            ),
            child: Row(
              children: <Widget>[
                Expanded(
                  child: Text(
                    task.targetHost.isEmpty
                        ? task.sourceScriptName
                        : task.targetHost,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: textTheme.bodyMedium?.copyWith(fontSize: 13),
                  ),
                ),
                const SizedBox(width: 12),
                Text(
                  task.stageLabel.isEmpty ? task.statusLabel : task.stageLabel,
                  style: textTheme.labelSmall?.copyWith(
                    fontSize: 10.5,
                    color: colors.accent,
                  ),
                ),
              ],
            ),
          ),
      ],
    );
  }
}
