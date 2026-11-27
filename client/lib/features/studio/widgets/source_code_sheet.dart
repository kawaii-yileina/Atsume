import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../controller/studio_controller.dart';
import '../model/studio_models.dart';
import 'studio_common.dart';

/// 源码面板：查看、编辑、历史与回退。
///
/// 内置源只读；数据库源可编辑，保存前由后端做静态扫描，保存后立即热重载。
Future<void> showSourceCodeSheet(
  BuildContext context, {
  required StudioController controller,
  required StudioSource source,
}) {
  return showDialog<void>(
    context: context,
    barrierDismissible: false,
    builder: (dialogContext) =>
        _SourceCodeDialog(controller: controller, source: source),
  );
}

class _SourceCodeDialog extends StatefulWidget {
  const _SourceCodeDialog({required this.controller, required this.source});

  final StudioController controller;
  final StudioSource source;

  @override
  State<_SourceCodeDialog> createState() => _SourceCodeDialogState();
}

class _SourceCodeDialogState extends State<_SourceCodeDialog> {
  final TextEditingController _code = TextEditingController();
  final ScrollController _historyScroll = ScrollController();
  List<ScriptHistory> _history = const <ScriptHistory>[];
  ScriptHistory? _preview;
  String _original = '';
  bool _loading = true;
  bool _saving = false;
  bool _restoring = false;
  String? _error;

  StudioController get _controller => widget.controller;
  StudioSource get _source => widget.source;
  bool get _readOnly => _source.builtin || _preview != null;
  bool get _dirty => !_readOnly && _code.text != _original;

  @override
  void initState() {
    super.initState();
    _code.addListener(_onCodeChanged);
    unawaited(_load());
  }

  @override
  void dispose() {
    _code.removeListener(_onCodeChanged);
    _code.dispose();
    _historyScroll.dispose();
    super.dispose();
  }

  void _onCodeChanged() {
    if (mounted) {
      setState(() {});
    }
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final content = _source.id != null
          ? await _controller.readSourceContent(_source.id!)
          : (await _controller.readScript(_source.scriptName)).content;
      final history = _source.id == null
          ? const <ScriptHistory>[]
          : await _controller.listHistory(_source.id!);
      if (!mounted) {
        return;
      }
      _original = content;
      _code.text = content;
      setState(() {
        _history = history;
        _loading = false;
      });
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _loading = false;
        _error = '$error';
      });
    }
  }

  Future<void> _save() async {
    final id = _source.id;
    if (id == null || _saving || !_dirty) {
      return;
    }
    setState(() => _saving = true);
    // 先固定本次提交的内容：保存期间用户继续输入的部分不算已保存，
    // 否则 _dirty 会变 false，关闭时不再提示，这段输入永久丢失。
    final submitted = _code.text;
    try {
      await _controller.saveSourceContent(id, submitted);
      final history = await _controller.listHistory(id);
      if (!mounted) {
        return;
      }
      _original = submitted;
      setState(() => _history = history);
      showStudioMessage(context, '已保存并立即生效。');
    } catch (error) {
      if (mounted) {
        showStudioMessage(context, '保存失败：$error', error: true);
      }
    } finally {
      if (mounted) {
        setState(() => _saving = false);
      }
    }
  }

  Future<void> _previewHistory(ScriptHistory item) async {
    final id = _source.id;
    if (id == null) {
      return;
    }
    try {
      final detail = await _controller.readHistory(id, item.id);
      if (!mounted) {
        return;
      }
      _code.text = detail.content;
      setState(() => _preview = detail);
    } catch (error) {
      if (mounted) {
        showStudioMessage(context, '读取历史版本失败：$error', error: true);
      }
    }
  }

  void _exitPreview() {
    _code.text = _original;
    setState(() => _preview = null);
  }

  Future<void> _restore() async {
    final id = _source.id;
    final preview = _preview;
    if (id == null || preview == null || _restoring) {
      return;
    }
    final confirmed = await confirmStudioAction(
      context,
      title: '恢复到这个版本？',
      message:
          '当前内容会先保留一份，恢复后仍可以再退回来。'
          '恢复会立即生效。',
      confirmLabel: '恢复并生效',
    );
    if (!confirmed || !mounted) {
      return;
    }
    setState(() => _restoring = true);
    try {
      await _controller.rollbackSource(id, preview.id);
      if (!mounted) {
        return;
      }
      _preview = null;
      await _load();
      if (mounted) {
        showStudioMessage(context, '已恢复到所选版本。');
      }
    } catch (error) {
      if (mounted) {
        showStudioMessage(context, '恢复失败：$error', error: true);
      }
    } finally {
      if (mounted) {
        setState(() => _restoring = false);
      }
    }
  }

  Future<void> _close() async {
    if (_dirty) {
      final discard = await confirmStudioAction(
        context,
        title: '放弃未保存的修改？',
        message: '脚本改动还没有保存，关闭后这些修改会丢失。',
        confirmLabel: '放弃修改',
        danger: true,
      );
      if (!discard) {
        return;
      }
    }
    if (mounted) {
      Navigator.of(context).pop();
    }
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final size = MediaQuery.sizeOf(context);
    final width = math.min(1160.0, size.width * 0.94);
    final height = math.min(800.0, size.height * 0.9);

    return CallbackShortcuts(
      bindings: <ShortcutActivator, VoidCallback>{
        const SingleActivator(LogicalKeyboardKey.keyS, control: true): () =>
            unawaited(_save()),
      },
      child: PopScope(
        canPop: false,
        onPopInvokedWithResult: (didPop, result) {
          if (!didPop) {
            unawaited(_close());
          }
        },
        child: Dialog(
          backgroundColor: colors.panel,
          insetPadding: const EdgeInsets.all(24),
          shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.lg),
          child: SizedBox(
            width: width,
            height: height,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                _buildHeader(context),
                Container(height: 1, color: colors.hairline),
                Expanded(
                  child: _loading
                      ? const Center(
                          child: CircularProgressIndicator(strokeWidth: 1.6),
                        )
                      : _error != null
                      ? _buildError(context)
                      : _buildBody(context),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildHeader(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final source = _source;

    return Padding(
      padding: const EdgeInsets.fromLTRB(24, 18, 14, 16),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Expanded(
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
                        style: textTheme.titleLarge?.copyWith(fontSize: 18),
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
                    if (!source.active) ...<Widget>[
                      const SizedBox(width: 6),
                      const StudioTag(label: '已停用', tone: StudioTagTone.faint),
                    ],
                    if (source.shadowedBuiltin) ...<Widget>[
                      const SizedBox(width: 6),
                      const StudioTag(
                        label: '已覆盖内置',
                        tone: StudioTagTone.accent,
                      ),
                    ],
                  ],
                ),
                const SizedBox(height: 6),
                Text(
                  source.scriptName,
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
          IconButton(
            onPressed: () => unawaited(_close()),
            tooltip: '关闭',
            icon: Icon(Icons.close, size: 18, color: colors.muted),
            style: IconButton.styleFrom(
              shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.sm),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildError(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          StudioEmptyState(
            title: '源码读取失败',
            message: _error ?? '本地服务没有返回脚本内容。',
            actions: <Widget>[
              OutlinedButton(
                onPressed: () => unawaited(_load()),
                child: const Text('重试'),
              ),
            ],
          ),
        ],
      ),
    );
  }

  Widget _buildBody(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    return LayoutBuilder(
      builder: (context, constraints) {
        final wide = constraints.maxWidth >= 900;
        final editor = _buildEditor(context);
        final history = _buildHistory(context);
        if (wide) {
          return Row(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: <Widget>[
              Expanded(child: editor),
              Container(width: 1, color: colors.hairline),
              SizedBox(width: 300, child: history),
            ],
          );
        }
        return Column(
          children: <Widget>[
            Expanded(child: editor),
            Container(height: 1, color: colors.hairline),
            SizedBox(height: 190, child: history),
          ],
        );
      },
    );
  }

  Widget _buildEditor(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        if (_source.builtin) ...<Widget>[
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 16, 20, 0),
            child: StudioCallout(
              title: '内置脚本只读',
              message:
                  '它随安装包提供，不能直接编辑。用「修复这个源」让 AI 在原脚本上改，'
                  '启用后替换内置版本，不会多出一个源。',
              actionLabel: '修复这个源',
              onAction: () {
                Navigator.of(context).pop();
                _controller.startFix(_source);
              },
            ),
          ),
        ],
        if (_preview != null) ...<Widget>[
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 16, 20, 0),
            child: Container(
              width: double.infinity,
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
              decoration: BoxDecoration(
                color: colors.accent.withValues(alpha: 0.07),
                border: Border.all(color: colors.hairline),
                borderRadius: AtsumeRadii.md,
              ),
              child: Row(
                children: <Widget>[
                  Expanded(
                    child: Text(
                      '预览 ${studioTimeLabel(_preview!.createTime)} 的版本'
                      '（${_preview!.note}），尚未恢复。',
                      style: textTheme.bodySmall?.copyWith(fontSize: 12),
                    ),
                  ),
                  const SizedBox(width: 10),
                  TextButton(
                    onPressed: _restoring ? null : () => unawaited(_restore()),
                    style: TextButton.styleFrom(
                      foregroundColor: colors.accent,
                      minimumSize: Size.zero,
                      tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                    ),
                    child: Text(_restoring ? '恢复中…' : '恢复此版本'),
                  ),
                  TextButton(
                    onPressed: _exitPreview,
                    style: TextButton.styleFrom(
                      foregroundColor: colors.muted,
                      minimumSize: Size.zero,
                      tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                    ),
                    child: const Text('退出预览'),
                  ),
                ],
              ),
            ),
          ),
        ],
        Padding(
          padding: const EdgeInsets.fromLTRB(20, 14, 20, 10),
          child: Row(
            children: <Widget>[
              Text(_readOnly ? '源码（只读）' : '源码', style: textTheme.labelSmall),
              const SizedBox(width: 10),
              Text(
                '${_code.text.length} 字符',
                style: textTheme.labelSmall?.copyWith(fontSize: 9.5),
              ),
              const Spacer(),
              if (!_source.builtin && _preview == null) ...<Widget>[
                if (_dirty)
                  Padding(
                    padding: const EdgeInsets.only(right: 10),
                    child: Text(
                      '有未保存的修改',
                      style: textTheme.bodySmall?.copyWith(
                        fontSize: 11,
                        color: colors.muted,
                      ),
                    ),
                  ),
                FilledButton(
                  onPressed: _dirty && !_saving
                      ? () => unawaited(_save())
                      : null,
                  style: FilledButton.styleFrom(
                    backgroundColor: colors.accent,
                    foregroundColor: colors.onAccent,
                    padding: const EdgeInsets.symmetric(
                      horizontal: 16,
                      vertical: 11,
                    ),
                    minimumSize: Size.zero,
                    tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                    shape: const RoundedRectangleBorder(
                      borderRadius: AtsumeRadii.md,
                    ),
                  ),
                  child: Text(
                    _saving ? '保存中…' : '保存并生效',
                    style: const TextStyle(fontSize: 12.5),
                  ),
                ),
              ],
            ],
          ),
        ),
        Expanded(
          child: Padding(
            padding: const EdgeInsets.fromLTRB(20, 0, 20, 20),
            child: Container(
              decoration: BoxDecoration(
                color: colors.ground,
                border: Border.all(color: colors.hairline),
                borderRadius: AtsumeRadii.md,
              ),
              clipBehavior: Clip.antiAlias,
              child: TextField(
                controller: _code,
                readOnly: _readOnly,
                expands: true,
                maxLines: null,
                minLines: null,
                textAlignVertical: TextAlignVertical.top,
                style: TextStyle(
                  fontFamily: AtsumeFonts.mono,
                  fontSize: 12,
                  height: 1.55,
                  color: colors.ink,
                ),
                decoration: const InputDecoration(
                  border: InputBorder.none,
                  enabledBorder: InputBorder.none,
                  focusedBorder: InputBorder.none,
                  contentPadding: EdgeInsets.all(14),
                ),
              ),
            ),
          ),
        ),
      ],
    );
  }

  Widget _buildHistory(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Padding(
          padding: const EdgeInsets.fromLTRB(18, 16, 18, 10),
          child: Row(
            children: <Widget>[
              Text('历史版本', style: textTheme.labelSmall),
              const Spacer(),
              Text(
                '最近 ${_history.length} 版',
                style: textTheme.labelSmall?.copyWith(fontSize: 9.5),
              ),
            ],
          ),
        ),
        Container(height: 1, color: colors.hairline),
        Expanded(
          child: _history.isEmpty
              ? Padding(
                  padding: const EdgeInsets.all(18),
                  child: Text(
                    _source.builtin
                        ? '内置脚本没有历史记录。'
                        : '还没有历史记录。保存或启用新版本时会自动保留一份。',
                    style: textTheme.bodySmall?.copyWith(fontSize: 11.5),
                  ),
                )
              : ListView.separated(
                  controller: _historyScroll,
                  padding: const EdgeInsets.symmetric(vertical: 6),
                  itemCount: _history.length,
                  separatorBuilder: (context, index) =>
                      Container(height: 1, color: colors.hairline),
                  itemBuilder: (context, index) {
                    final item = _history[index];
                    final selected = _preview?.id == item.id;
                    return InkWell(
                      onTap: () => unawaited(_previewHistory(item)),
                      child: Container(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 18,
                          vertical: 10,
                        ),
                        color: selected
                            ? colors.accent.withValues(alpha: 0.07)
                            : null,
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: <Widget>[
                            Text(
                              studioTimeLabel(item.createTime),
                              style: textTheme.labelMedium?.copyWith(
                                fontFamily: AtsumeFonts.mono,
                                fontSize: 10.5,
                                color: selected ? colors.accent : colors.ink,
                              ),
                            ),
                            const SizedBox(height: 3),
                            Text(
                              item.note.isEmpty ? '内容变更前' : item.note,
                              style: textTheme.bodySmall?.copyWith(
                                fontSize: 11,
                                color: colors.muted,
                              ),
                            ),
                          ],
                        ),
                      ),
                    );
                  },
                ),
        ),
      ],
    );
  }
}
