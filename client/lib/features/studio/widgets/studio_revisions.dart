import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../controller/studio_controller.dart';
import '../model/studio_models.dart';
import 'studio_common.dart';
import 'studio_tasks.dart';

/// 待启用：AI 已通过全部检查、等用户点启用的版本。
class StudioRevisionsSection extends StatelessWidget {
  const StudioRevisionsSection({super.key, required this.controller});

  final StudioController controller;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final pending = controller.pendingRevisions;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        StudioSectionHeader(
          title: '待启用',
          subtitle:
              '通过代码检查、安全审核、试运行和内容质量检查的版本会出现在这里。'
              '启用后立即生效，不需要重启。',
          trailing: <Widget>[
            OutlinedButton(
              onPressed: () => unawaited(controller.reloadRevisions()),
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
              child: const Text('刷新'),
            ),
          ],
        ),
        const SizedBox(height: 8),
        if (controller.revisionPhase == StudioPhase.loading)
          const Padding(
            padding: EdgeInsets.only(top: 40),
            child: Center(child: CircularProgressIndicator(strokeWidth: 1.6)),
          )
        else if (controller.revisionPhase == StudioPhase.failed)
          StudioEmptyState(
            title: '待启用列表读取失败',
            message: controller.revisionError ?? '本地服务没有返回修订列表。',
            actions: <Widget>[
              OutlinedButton(
                onPressed: () => unawaited(controller.reloadRevisions()),
                child: const Text('重试'),
              ),
            ],
          )
        else if (pending.isEmpty)
          const StudioEmptyState(
            title: '没有等待启用的脚本',
            message:
                'AI 通过全部检查后，版本会出现在这里。'
                '任务还在执行就去「任务」看进度。',
          )
        else
          Column(
            children: <Widget>[
              for (final revision in pending)
                _RevisionRow(revision: revision, controller: controller),
            ],
          ),
      ],
    );
  }
}

class _RevisionRow extends StatefulWidget {
  const _RevisionRow({required this.revision, required this.controller});

  final StudioRevision revision;
  final StudioController controller;

  @override
  State<_RevisionRow> createState() => _RevisionRowState();
}

class _RevisionRowState extends State<_RevisionRow> {
  bool _hovered = false;
  bool _busy = false;

  StudioRevision get _revision => widget.revision;

  String get _typeLabel {
    for (final source in widget.controller.sources) {
      if (source.scriptName == _revision.scriptName) {
        return source.typeLabel;
      }
    }
    return '脚本';
  }

  Future<void> _apply() async {
    final confirmed = await confirmStudioAction(
      context,
      title: '启用「${_revision.title}」？',
      message:
          '启用后立即生效，回索引页或图库就能搜到。'
          '如果与内置源同名，会替换内置版本，不会新增一个源。',
      confirmLabel: '启用',
    );
    if (!confirmed || !mounted) {
      return;
    }
    setState(() => _busy = true);
    try {
      await widget.controller.applyRevision(_revision);
      if (mounted) {
        showStudioMessage(context, '已启用，现有结果立即可搜。');
      }
    } catch (error) {
      if (mounted) {
        showStudioMessage(context, '启用失败：$error', error: true);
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
      title: '删除这个版本？',
      message: '只删除这一版 AI 生成的脚本，不影响当前生效的版本。删除后不能恢复。',
      confirmLabel: '删除',
      danger: true,
    );
    if (!confirmed || !mounted) {
      return;
    }
    setState(() => _busy = true);
    try {
      await widget.controller.deleteRevision(_revision);
      if (mounted) {
        showStudioMessage(context, '版本已删除。');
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

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final host = _revision.targetHost;

    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => setState(() => _hovered = true),
      onExit: (_) => setState(() => _hovered = false),
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: () => showScriptCodeDialog(
          context,
          title: '${_revision.title} · 第 ${_revision.roundNo} 轮',
          content: _revision.content,
        ),
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 14),
          decoration: BoxDecoration(
            border: Border(bottom: BorderSide(color: colors.hairline)),
          ),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Expanded(
                flex: 3,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Row(
                      children: <Widget>[
                        Flexible(
                          child: Text(
                            _revision.title,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: textTheme.bodyMedium?.copyWith(
                              fontSize: 14,
                              color: _hovered ? colors.accent : colors.ink,
                            ),
                          ),
                        ),
                        const SizedBox(width: 10),
                        StudioTag(label: _typeLabel),
                        if (_revision.kind == 'FIX') ...<Widget>[
                          const SizedBox(width: 6),
                          const StudioTag(
                            label: '修复',
                            tone: StudioTagTone.accent,
                          ),
                        ],
                      ],
                    ),
                    const SizedBox(height: 5),
                    Text(
                      '${_revision.scriptName}${host.isEmpty ? '' : ' · $host'} · 第 ${_revision.roundNo} 轮',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.labelSmall?.copyWith(fontSize: 10.5),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 16),
              SizedBox(
                width: 236,
                child: Wrap(
                  spacing: 6,
                  runSpacing: 6,
                  children: <Widget>[
                    StudioTag(
                      label: '代码',
                      tone: _revision.staticStatus == 'PASS'
                          ? StudioTagTone.accent
                          : StudioTagTone.faint,
                    ),
                    StudioTag(
                      label: '安全',
                      tone: _revision.aiReviewStatus == 'SAFE'
                          ? StudioTagTone.accent
                          : StudioTagTone.faint,
                    ),
                    StudioTag(
                      label: '试运行',
                      tone: _revision.testStatus == 'PASS'
                          ? StudioTagTone.accent
                          : StudioTagTone.faint,
                    ),
                    StudioTag(
                      label: '分页',
                      tone: switch (_revision.paginationStatus) {
                        'PASS' => StudioTagTone.accent,
                        'SKIPPED' => StudioTagTone.neutral,
                        'FAIL' => StudioTagTone.danger,
                        _ => StudioTagTone.faint,
                      },
                    ),
                    StudioTag(
                      label: '质量',
                      tone: _revision.qualityStatus == 'PASS'
                          ? StudioTagTone.accent
                          : StudioTagTone.faint,
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 14),
              SizedBox(
                width: 78,
                child: Text(
                  studioTimeLabel(_revision.createTime),
                  style: textTheme.labelSmall?.copyWith(
                    fontSize: 10,
                    color: colors.muted,
                  ),
                ),
              ),
              const SizedBox(width: 8),
              FilledButton(
                onPressed: _busy ? null : () => unawaited(_apply()),
                style: FilledButton.styleFrom(
                  backgroundColor: colors.accent,
                  foregroundColor: colors.onAccent,
                  padding: const EdgeInsets.symmetric(
                    horizontal: 14,
                    vertical: 11,
                  ),
                  minimumSize: Size.zero,
                  tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                  shape: const RoundedRectangleBorder(
                    borderRadius: AtsumeRadii.md,
                  ),
                ),
                child: const Text('启用', style: TextStyle(fontSize: 12.5)),
              ),
              const SizedBox(width: 4),
              IconButton(
                onPressed: _busy ? null : () => unawaited(_delete()),
                tooltip: '删除这个版本',
                icon: Icon(Icons.delete_outline, size: 17, color: colors.muted),
                style: IconButton.styleFrom(
                  shape: const RoundedRectangleBorder(
                    borderRadius: AtsumeRadii.sm,
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
