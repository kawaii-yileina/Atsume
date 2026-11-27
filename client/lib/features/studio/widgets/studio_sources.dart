import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../controller/studio_controller.dart';
import '../data/script_transfer_service.dart';
import '../model/studio_models.dart';
import 'source_code_sheet.dart';
import 'source_health_sheet.dart';
import 'studio_common.dart';

/// 脚本源：内置和自己接的源统一列出，健康状态、启停和源码入口都在一行里。
class StudioSourcesSection extends StatelessWidget {
  const StudioSourcesSection({super.key, required this.controller});

  final StudioController controller;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final sources = controller.filteredSources;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        StudioSectionHeader(
          title: '脚本源',
          subtitle: '内置源随安装包提供，自己接入的源也在这里管理。搜索、详情、播放解析分别统计，试跑不计入。',
          trailing: <Widget>[
            _SourceTransferActions(controller: controller),
            OutlinedButton(
              onPressed: () => unawaited(_reloadScripts(context)),
              style: OutlinedButton.styleFrom(
                foregroundColor: colors.ink,
                side: BorderSide(color: colors.hairline),
                shape: const RoundedRectangleBorder(
                  borderRadius: AtsumeRadii.md,
                ),
                padding: const EdgeInsets.symmetric(
                  horizontal: 14,
                  vertical: 10,
                ),
                minimumSize: Size.zero,
                tapTargetSize: MaterialTapTargetSize.shrinkWrap,
              ),
              child: const Text('重新加载脚本'),
            ),
          ],
        ),
        const SizedBox(height: 14),
        Row(
          children: <Widget>[
            if (controller.domainFilter != null) ...<Widget>[
              _FilterChip(
                label: '${controller.domainFilter!.label} ×',
                selected: true,
                onTap: () => controller.selectDomain(null),
              ),
              const SizedBox(width: 10),
            ],
            for (final item in <(String, String)>[
              ('ALL', '全部'),
              ('ACTIVE', '可用'),
              ('DISABLED', '已停用'),
              ('ERROR', '异常'),
            ])
              Padding(
                padding: const EdgeInsets.only(right: 8),
                child: _FilterChip(
                  label: item.$2,
                  selected: controller.sourceStatusFilter == item.$1,
                  onTap: () => controller.setSourceStatusFilter(item.$1),
                ),
              ),
            const Spacer(),
            Text(
              '${sources.length} 条',
              style: textTheme.labelSmall?.copyWith(fontSize: 10.5),
            ),
          ],
        ),
        const SizedBox(height: 14),
        if (controller.sourcePhase == StudioPhase.loading)
          const Padding(
            padding: EdgeInsets.only(top: 40),
            child: Center(child: CircularProgressIndicator(strokeWidth: 1.6)),
          )
        else if (controller.sourcePhase == StudioPhase.failed)
          StudioEmptyState(
            title: '脚本源读取失败',
            message: controller.sourceError ?? '本地服务没有返回脚本源列表。',
            actions: <Widget>[
              OutlinedButton(
                onPressed: () => unawaited(controller.reloadSources()),
                child: const Text('重试'),
              ),
            ],
          )
        else if (sources.isEmpty)
          StudioEmptyState(
            title: '这个筛选下没有源',
            message: controller.domainFilter == null
                ? '还没有接入任何源。去「接入」让 AI 写第一份脚本。'
                : '这个类型还没有可用源，可以在「接入」里补一个。',
            actions: <Widget>[
              FilledButton(
                onPressed: () =>
                    controller.switchSection(StudioSection.compose),
                style: FilledButton.styleFrom(
                  backgroundColor: colors.accent,
                  foregroundColor: colors.onAccent,
                  shape: const RoundedRectangleBorder(
                    borderRadius: AtsumeRadii.md,
                  ),
                ),
                child: const Text('去接入'),
              ),
            ],
          )
        else
          Column(
            children: <Widget>[
              for (final source in sources)
                _SourceRow(source: source, controller: controller),
            ],
          ),
      ],
    );
  }

  Future<void> _reloadScripts(BuildContext context) async {
    try {
      await controller.reloadScriptsNow();
      if (context.mounted) {
        showStudioMessage(context, '脚本已重新加载。');
      }
    } catch (error) {
      if (context.mounted) {
        showStudioMessage(context, '重新加载失败：$error', error: true);
      }
    }
  }
}

/// 脚本源顶部的导入/导出入口。
///
/// 文件选择和覆盖确认放在这里，实际导入和刷新交给 controller，
/// 避免把文件读写散落到页面各处。
class _SourceTransferActions extends StatefulWidget {
  const _SourceTransferActions({required this.controller});

  final StudioController controller;

  @override
  State<_SourceTransferActions> createState() => _SourceTransferActionsState();
}

class _SourceTransferActionsState extends State<_SourceTransferActions> {
  bool _busy = false;

  Future<void> _importScripts() async {
    if (_busy) {
      return;
    }
    setState(() => _busy = true);
    try {
      final files = await pickScriptFiles();
      if (!mounted || files.isEmpty) {
        return;
      }
      final existingNames = widget.controller.sources
          .map((source) => source.scriptName)
          .toSet();
      final seenNames = <String>{};
      final skipped = <String>[];
      final importable = <ScriptImportFile>[];
      for (final file in files) {
        final scriptName = file.scriptName;
        if (scriptName == null) {
          skipped.add('${file.fileName}：没有识别到 atsume-script 元数据');
          continue;
        }
        if (!seenNames.add(scriptName)) {
          skipped.add('${file.fileName}：与本次选择的其他文件同名');
          continue;
        }
        importable.add(file);
      }
      if (importable.isEmpty) {
        showStudioMessage(
          context,
          skipped.isEmpty ? '没有可导入的脚本。' : '没有可导入的脚本。${skipped.first}',
          error: true,
        );
        return;
      }

      final overwriteNames = importable
          .where((file) => existingNames.contains(file.scriptName))
          .map((file) => file.scriptName!)
          .toSet();
      final newNames = importable
          .where((file) => !overwriteNames.contains(file.scriptName))
          .map((file) => file.scriptName!)
          .toList();
      final message = StringBuffer('将导入 ${importable.length} 个脚本。');
      if (newNames.isNotEmpty) {
        message.write('\n新增：${newNames.join('、')}');
      }
      if (overwriteNames.isNotEmpty) {
        message.write('\n覆盖同名：${overwriteNames.join('、')}，旧内容会保留为历史版本。');
      }
      if (skipped.isNotEmpty) {
        message.write('\n跳过：${skipped.join('；')}');
      }
      final confirmed = await confirmStudioAction(
        context,
        title: '导入脚本',
        message: message.toString(),
        confirmLabel: '导入',
      );
      if (!confirmed || !mounted) {
        return;
      }

      var imported = 0;
      var overwritten = 0;
      final errors = <String>[];
      for (final file in importable) {
        final isOverwrite = overwriteNames.contains(file.scriptName);
        try {
          await widget.controller.importScript(
            file.content,
            overwrite: isOverwrite,
          );
          if (isOverwrite) {
            overwritten++;
          } else {
            imported++;
          }
        } catch (error) {
          errors.add('${file.fileName}：$error');
        }
      }
      if (!mounted) {
        return;
      }
      if (errors.isEmpty) {
        showStudioMessage(context, '导入完成：新增 $imported 个，覆盖 $overwritten 个。');
      } else {
        showStudioMessage(
          context,
          '导入完成：成功 ${imported + overwritten} 个，失败 ${errors.length} 个。${errors.first}',
          error: true,
        );
      }
    } catch (error) {
      if (mounted) {
        showStudioMessage(context, '导入失败：$error', error: true);
      }
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  Future<void> _exportAll() async {
    if (_busy) {
      return;
    }
    String? directory;
    try {
      directory = await pickScriptExportDirectory();
    } catch (error) {
      if (mounted) {
        showStudioMessage(context, '打开目录选择器失败：$error', error: true);
      }
      return;
    }
    if (!mounted || directory == null) {
      return;
    }
    setState(() => _busy = true);
    var exported = 0;
    final errors = <String>[];
    try {
      for (final source in widget.controller.sources) {
        try {
          final content = await widget.controller.readContentForSource(source);
          final path = scriptPathInDirectory(directory, source.scriptName);
          await writeScriptFile(path, content);
          exported++;
        } catch (error) {
          errors.add('${source.scriptName}：$error');
        }
      }
      if (!mounted) {
        return;
      }
      if (errors.isEmpty) {
        showStudioMessage(context, '已导出 $exported 个脚本到 $directory');
      } else {
        showStudioMessage(
          context,
          '已导出 $exported 个脚本，失败 ${errors.length} 个。${errors.first}',
          error: true,
        );
      }
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final style = OutlinedButton.styleFrom(
      foregroundColor: colors.ink,
      side: BorderSide(color: colors.hairline),
      shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
      minimumSize: Size.zero,
      tapTargetSize: MaterialTapTargetSize.shrinkWrap,
    );
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: <Widget>[
        OutlinedButton(
          onPressed: _busy ? null : () => unawaited(_importScripts()),
          style: style,
          child: const Text('导入脚本'),
        ),
        const SizedBox(width: 8),
        OutlinedButton(
          onPressed: _busy ? null : () => unawaited(_exportAll()),
          style: style,
          child: const Text('导出全部'),
        ),
      ],
    );
  }
}

class _FilterChip extends StatelessWidget {
  const _FilterChip({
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
            fontSize: 12,
            color: selected ? colors.accent : colors.ink,
          ),
        ),
      ),
    );
  }
}

class _SourceRow extends StatefulWidget {
  const _SourceRow({required this.source, required this.controller});

  final StudioSource source;
  final StudioController controller;

  @override
  State<_SourceRow> createState() => _SourceRowState();
}

class _SourceRowState extends State<_SourceRow> {
  final MenuController _menu = MenuController();
  bool _hovered = false;
  bool _busy = false;

  StudioSource get _source => widget.source;

  Future<void> _openCode() async {
    await showSourceCodeSheet(
      context,
      controller: widget.controller,
      source: _source,
    );
    if (mounted) {
      setState(() {});
    }
  }

  Future<void> _openHealth() async {
    await showSourceHealthSheet(
      context,
      controller: widget.controller,
      source: _source,
    );
    if (mounted) {
      setState(() {});
    }
  }

  Future<void> _toggle() async {
    setState(() => _busy = true);
    try {
      await widget.controller.toggleSource(_source);
      if (mounted) {
        showStudioMessage(context, _source.active ? '已停用这个版本。' : '已启用这个版本。');
      }
    } catch (error) {
      if (mounted) {
        showStudioMessage(context, '切换失败：$error', error: true);
      }
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  Future<void> _delete() async {
    final confirmed = await confirmStudioAction(
      context,
      title: _source.shadowedBuiltin ? '恢复内置版本？' : '删除这个源？',
      message: _source.shadowedBuiltin
          ? '会删除你保存的同名版本，改用安装包里的内置脚本。'
          : '会删除这份脚本，删除后不能恢复。收藏和观看记录不受影响。',
      confirmLabel: _source.shadowedBuiltin ? '恢复内置' : '删除',
      danger: true,
    );
    if (!confirmed || !mounted) {
      return;
    }
    setState(() => _busy = true);
    try {
      await widget.controller.deleteSource(_source);
      if (mounted) {
        showStudioMessage(context, '已删除。');
      }
    } catch (error) {
      if (mounted) {
        showStudioMessage(context, '删除失败：$error', error: true);
      }
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  void _fix() {
    widget.controller.startFix(_source);
  }

  Future<void> _export() async {
    if (_busy) {
      return;
    }
    setState(() => _busy = true);
    try {
      final content = await widget.controller.readContentForSource(_source);
      final path = await pickScriptExportPath(_source.scriptName);
      if (path == null) {
        return;
      }
      await writeScriptFile(path, content);
      if (mounted) {
        showStudioMessage(context, '已导出到 $path');
      }
    } catch (error) {
      if (mounted) {
        showStudioMessage(context, '导出失败：$error', error: true);
      }
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final source = _source;
    final host = source.host.isNotEmpty
        ? source.host
        : (source.allowedHosts.isNotEmpty ? source.allowedHosts.first : '');

    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => setState(() => _hovered = true),
      onExit: (_) => setState(() => _hovered = false),
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: () => unawaited(_openCode()),
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 12),
          decoration: BoxDecoration(
            border: Border(bottom: BorderSide(color: colors.hairline)),
          ),
          child: Row(
            children: <Widget>[
              SizedBox(
                width: 30,
                child: Text(
                  source.active ? '·' : '×',
                  style: textTheme.titleLarge?.copyWith(
                    color: source.active ? colors.accent : colors.strong,
                  ),
                ),
              ),
              Expanded(
                flex: 3,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Row(
                      children: <Widget>[
                        Flexible(
                          child: Text(
                            source.displayName.isEmpty
                                ? source.scriptName
                                : source.displayName,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: textTheme.bodyMedium?.copyWith(
                              fontSize: 14,
                              color: _hovered ? colors.accent : colors.ink,
                            ),
                          ),
                        ),
                        const SizedBox(width: 10),
                        StudioTag(label: source.typeLabel),
                        const SizedBox(width: 6),
                        StudioTag(
                          label: source.builtin ? '内置' : '我的',
                          tone: source.builtin
                              ? StudioTagTone.faint
                              : StudioTagTone.neutral,
                        ),
                        if (source.shadowedBuiltin) ...<Widget>[
                          const SizedBox(width: 6),
                          const StudioTag(
                            label: '已覆盖内置',
                            tone: StudioTagTone.accent,
                          ),
                        ],
                      ],
                    ),
                    const SizedBox(height: 5),
                    Text(
                      '${source.scriptName}${host.isEmpty ? '' : ' · $host'}',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.labelSmall?.copyWith(
                        fontSize: 10.5,
                        fontFamily: AtsumeFonts.mono,
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 16),
              SizedBox(
                width: 168,
                child: _HealthCell(
                  health: source.health,
                  active: source.active,
                  onTap: source.active ? () => unawaited(_openHealth()) : null,
                ),
              ),
              SizedBox(
                width: 92,
                child: Text(
                  source.lastReloadTime == null
                      ? ''
                      : _timeLabel(source.lastReloadTime!),
                  style: textTheme.labelSmall?.copyWith(
                    fontSize: 10,
                    color: colors.muted,
                  ),
                ),
              ),
              TextButton(
                onPressed: _busy ? null : () => unawaited(_openCode()),
                style: TextButton.styleFrom(
                  foregroundColor: colors.accent,
                  minimumSize: Size.zero,
                  tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                  padding: const EdgeInsets.symmetric(horizontal: 8),
                ),
                child: const Text('查看源码', style: TextStyle(fontSize: 12)),
              ),
              MenuAnchor(
                controller: _menu,
                alignmentOffset: const Offset(-150, 4),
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
                  _menuItem(
                    context,
                    label: '导出脚本',
                    onTap: () => unawaited(_export()),
                  ),
                  _menuItem(context, label: '修复这个源', onTap: _fix),
                  if (source.editable && !source.shadowedBuiltin)
                    _menuItem(
                      context,
                      label: source.active ? '停用这个版本' : '启用这个版本',
                      onTap: () => unawaited(_toggle()),
                    ),
                  if (source.editable)
                    _menuItem(
                      context,
                      label: source.shadowedBuiltin ? '恢复内置版本' : '删除这个源',
                      danger: true,
                      onTap: () => unawaited(_delete()),
                    ),
                ],
                child: IconButton(
                  onPressed: _busy ? null : () => _menu.open(),
                  tooltip: '更多操作',
                  icon: Icon(Icons.more_horiz, size: 18, color: colors.muted),
                  style: IconButton.styleFrom(
                    shape: const RoundedRectangleBorder(
                      borderRadius: AtsumeRadii.sm,
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _menuItem(
    BuildContext context, {
    required String label,
    required VoidCallback onTap,
    bool danger = false,
  }) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    return MenuItemButton(
      onPressed: () {
        _menu.close();
        onTap();
      },
      style: MenuItemButton.styleFrom(
        foregroundColor: danger ? colors.danger : colors.ink,
        padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 4),
        minimumSize: const Size(150, 38),
        textStyle: textTheme.bodyMedium?.copyWith(fontSize: 13),
      ),
      child: Text(label),
    );
  }

  String _timeLabel(DateTime time) {
    final local = time.toLocal();
    final month = local.month.toString().padLeft(2, '0');
    final day = local.day.toString().padLeft(2, '0');
    final hour = local.hour.toString().padLeft(2, '0');
    final minute = local.minute.toString().padLeft(2, '0');
    return '$month-$day $hour:$minute';
  }
}

/// 列表行里的健康状态：一行结论，一行最近一次成功/失败，点击看详情。
class _HealthCell extends StatelessWidget {
  const _HealthCell({
    required this.health,
    required this.active,
    required this.onTap,
  });

  final StudioHealth health;
  final bool active;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final label = active ? health.statusLabel : '已停用';
    final tone = !active
        ? colors.strong
        : health.healthy
        ? colors.muted
        : health.verificationPending || health.cooling
        ? colors.accent
        : colors.danger;
    final secondary = _secondaryLabel();

    return InkWell(
      onTap: onTap,
      borderRadius: AtsumeRadii.sm,
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 3, horizontal: 4),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Row(
              children: <Widget>[
                Container(
                  width: 6,
                  height: 6,
                  decoration: BoxDecoration(
                    color: tone,
                    shape: BoxShape.circle,
                  ),
                ),
                const SizedBox(width: 7),
                Flexible(
                  child: Text(
                    label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: textTheme.bodySmall?.copyWith(
                      fontSize: 11.5,
                      color: tone,
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 3),
            Text(
              secondary,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: textTheme.labelSmall?.copyWith(
                fontSize: 10,
                color: colors.muted,
              ),
            ),
          ],
        ),
      ),
    );
  }

  String _secondaryLabel() {
    if (!active) {
      return '不参与搜索';
    }
    if (health.lastFailureTime != null && health.lastSuccessTime == null) {
      return '上次失败 ${_shortAge(health.lastFailureTime!)}';
    }
    if (health.lastSuccessTime != null) {
      return '上次成功 ${_shortAge(health.lastSuccessTime!)}';
    }
    return '还没有运行记录';
  }
}

String _shortAge(DateTime time) {
  final diff = DateTime.now().difference(time.toLocal());
  if (diff.isNegative || diff.inMinutes < 1) {
    return '刚刚';
  }
  if (diff.inMinutes < 60) {
    return '${diff.inMinutes} 分钟前';
  }
  if (diff.inHours < 24) {
    return '${diff.inHours} 小时前';
  }
  return '${diff.inDays} 天前';
}
