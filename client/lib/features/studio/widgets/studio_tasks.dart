import 'dart:async';
import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../controller/studio_controller.dart';
import '../model/studio_models.dart';
import 'studio_common.dart';

/// 任务分区：AI 开发/修复任务的进度与结果。
class StudioTasksSection extends StatelessWidget {
  const StudioTasksSection({super.key, required this.controller});

  final StudioController controller;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final running = controller.tasks.where((task) => task.running).length;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        StudioSectionHeader(
          title: '任务',
          subtitle: running > 0
              ? '$running 个任务正在执行，进度每 2 秒自动刷新。'
              : '每次接入或修复都会生成一条任务，失败原因和检查结果都记录在这里。',
          trailing: <Widget>[
            OutlinedButton(
              onPressed: () => unawaited(controller.reloadTasks()),
              style: _secondaryStyle(colors),
              child: const Text('刷新'),
            ),
          ],
        ),
        const SizedBox(height: 8),
        if (controller.taskPhase == StudioPhase.loading)
          const Padding(
            padding: EdgeInsets.only(top: 40),
            child: Center(child: CircularProgressIndicator(strokeWidth: 1.6)),
          )
        else if (controller.taskPhase == StudioPhase.failed)
          StudioEmptyState(
            title: '任务读取失败',
            message: controller.taskError ?? '本地服务没有返回任务列表。',
            actions: <Widget>[
              OutlinedButton(
                onPressed: () => unawaited(controller.reloadTasks()),
                style: _secondaryStyle(colors),
                child: const Text('重试'),
              ),
            ],
          )
        else if (controller.tasks.isEmpty)
          StudioEmptyState(
            title: '还没有任务',
            message: '在「接入」里填写站点地址和需求，任务的进度会显示在这里。',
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
              for (final task in controller.tasks)
                _TaskRow(
                  task: task,
                  controller: controller,
                  onOpen: () => unawaited(
                    showTaskDetailDialog(context, controller, task),
                  ),
                ),
              if (controller.taskHasNext) ...<Widget>[
                const SizedBox(height: 16),
                OutlinedButton(
                  onPressed: controller.taskLoadingMore
                      ? null
                      : () => unawaited(controller.loadMoreTasks()),
                  style: _secondaryStyle(colors),
                  child: Text(controller.taskLoadingMore ? '加载中…' : '加载更多'),
                ),
              ],
              if (controller.taskError != null) ...<Widget>[
                const SizedBox(height: 10),
                Text(
                  controller.taskError!,
                  style: textTheme.bodySmall?.copyWith(color: colors.danger),
                ),
              ],
            ],
          ),
      ],
    );
  }
}

ButtonStyle _secondaryStyle(AtsumeColors colors) {
  return OutlinedButton.styleFrom(
    foregroundColor: colors.ink,
    side: BorderSide(color: colors.hairline),
    shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
    padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
    minimumSize: Size.zero,
    tapTargetSize: MaterialTapTargetSize.shrinkWrap,
  );
}

class _TaskRow extends StatefulWidget {
  const _TaskRow({
    required this.task,
    required this.controller,
    required this.onOpen,
  });

  final StudioTask task;
  final StudioController controller;
  final VoidCallback onOpen;

  @override
  State<_TaskRow> createState() => _TaskRowState();
}

class _TaskRowState extends State<_TaskRow> {
  bool _hovered = false;
  bool _busy = false;

  Future<void> _cancel() async {
    setState(() => _busy = true);
    try {
      await widget.controller.cancelTask(widget.task);
      if (mounted) {
        showStudioMessage(context, '已请求取消，正在停止当前轮次。');
      }
    } catch (error) {
      if (mounted) {
        showStudioMessage(context, '取消失败：$error', error: true);
      }
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  Future<void> _retry() async {
    setState(() => _busy = true);
    try {
      final task = widget.task;
      await widget.controller.retryTask(task);
      if (mounted) {
        // 任务列表接口没有续跑轮次，只有时间线才有；这里不写具体轮次，避免和
        // 详情弹窗里按 resumeRoundNo 显示的轮次对不上。
        showStudioMessage(
          context,
          task.canResume
              ? '已排队，将从「${task.resumeNodeText}」继续，复用已有脚本，不会重新生成。'
              : '已重新排队，将从生成脚本开始。',
        );
      }
    } catch (error) {
      if (mounted) {
        showStudioMessage(context, '重新开始失败：$error', error: true);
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
    final task = widget.task;
    final title = task.sourceScriptName.isNotEmpty
        ? task.sourceScriptName
        : (task.targetHost.isNotEmpty ? task.targetHost : task.taskNo);
    final round = task.roundNo <= 0 ? 1 : task.roundNo;
    // 续跑与普通重跑必须在列表上就能区分：用户要先知道会从哪个阶段继续
    final progressText = task.running
        ? (task.resuming
              ? (task.stage == 'QUEUED'
                    ? '第 $round 轮 · 已排队，从「${task.resumeNodeText}」续跑'
                    : '第 $round 轮 · ${task.stageLabel}（续跑）')
              : '第 $round 轮 · ${task.stageLabel}')
        : (task.succeededWithWarning
              ? '第 ${task.roundNo} 轮 · 已完成，分页未验证'
              : (task.canResume
                    ? '第 $round 轮 · ${task.resumeHint}'
                    : (task.errorMessage.isNotEmpty
                          ? task.errorMessage
                          : '第 ${task.roundNo} 轮')));

    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => setState(() => _hovered = true),
      onExit: (_) => setState(() => _hovered = false),
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: widget.onOpen,
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 13),
          decoration: BoxDecoration(
            border: Border(bottom: BorderSide(color: colors.hairline)),
          ),
          child: Row(
            children: <Widget>[
              SizedBox(
                width: 104,
                child: Text(
                  task.taskNo,
                  style: textTheme.labelMedium?.copyWith(
                    fontFamily: AtsumeFonts.mono,
                    fontSize: 11,
                    color: _hovered ? colors.accent : colors.muted,
                  ),
                ),
              ),
              StudioTag(
                label: task.kindLabel,
                tone: task.fix ? StudioTagTone.accent : StudioTagTone.neutral,
              ),
              const SizedBox(width: 12),
              Expanded(
                flex: 3,
                child: Text(
                  title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.bodyMedium?.copyWith(
                    fontSize: 13.5,
                    color: _hovered ? colors.accent : colors.ink,
                  ),
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                flex: 2,
                child: Text(
                  progressText,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.bodySmall?.copyWith(
                    fontSize: 11.5,
                    color: task.failed ? colors.danger : colors.muted,
                  ),
                ),
              ),
              const SizedBox(width: 12),
              SizedBox(
                width: 76,
                child: Text(
                  task.statusLabel,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.labelSmall?.copyWith(
                    fontSize: 10.5,
                    color: task.failed
                        ? colors.danger
                        : task.succeededWithWarning
                        ? colors.accent
                        : task.succeeded
                        ? colors.accent
                        : colors.muted,
                  ),
                ),
              ),
              SizedBox(
                width: 84,
                child: Text(
                  studioTimeLabel(task.createTime),
                  style: textTheme.labelSmall?.copyWith(
                    fontSize: 10,
                    color: colors.muted,
                  ),
                ),
              ),
              if (task.running)
                _SmallAction(
                  label: _busy ? '取消中' : '取消',
                  busy: _busy,
                  onTap: _cancel,
                )
              else if (task.failed || task.status == 'CANCELED')
                _SmallAction(
                  label: _busy ? '提交中' : (task.canResume ? '续跑' : '重试'),
                  busy: _busy,
                  onTap: _retry,
                )
              else
                const SizedBox(width: 52),
            ],
          ),
        ),
      ),
    );
  }
}

class _SmallAction extends StatelessWidget {
  const _SmallAction({
    required this.label,
    required this.busy,
    required this.onTap,
  });

  final String label;
  final bool busy;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    return SizedBox(
      width: 52,
      child: TextButton(
        onPressed: busy ? null : onTap,
        style: TextButton.styleFrom(
          foregroundColor: colors.muted,
          padding: EdgeInsets.zero,
          minimumSize: Size.zero,
          tapTargetSize: MaterialTapTargetSize.shrinkWrap,
        ),
        child: Text(label, style: const TextStyle(fontSize: 11.5)),
      ),
    );
  }
}

/// 任务详情：结论、按轮分组的过程时间线、失败原因和可执行动作。
Future<void> showTaskDetailDialog(
  BuildContext context,
  StudioController controller,
  StudioTask task,
) async {
  await showDialog<void>(
    context: context,
    builder: (dialogContext) =>
        _TaskDetailDialog(controller: controller, task: task),
  );
}

/// 任务详情弹窗：打开时拉时间线，任务仍在运行时每 2 秒刷新一次。
class _TaskDetailDialog extends StatefulWidget {
  const _TaskDetailDialog({required this.controller, required this.task});

  final StudioController controller;
  final StudioTask task;

  @override
  State<_TaskDetailDialog> createState() => _TaskDetailDialogState();
}

class _TaskDetailDialogState extends State<_TaskDetailDialog> {
  StudioTimeline? _timeline;
  String? _error;
  bool _loading = true;
  Timer? _timer;

  @override
  void initState() {
    super.initState();
    _load();
    if (widget.task.running) {
      _timer = Timer.periodic(
        const Duration(seconds: 2),
        (_) => _load(silent: true),
      );
    }
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  Future<void> _load({bool silent = false}) async {
    if (!silent) {
      setState(() {
        _loading = true;
        _error = null;
      });
    }
    try {
      final timeline = await widget.controller.loadTimeline(widget.task);
      if (!mounted) {
        return;
      }
      setState(() {
        _timeline = timeline;
        _loading = false;
        _error = null;
      });
      if (!timeline.running) {
        _timer?.cancel();
        _timer = null;
      }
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

  StudioRevision? _latestRevision() {
    StudioRevision? revision;
    for (final item in widget.controller.revisions) {
      if (item.taskId == widget.task.id &&
          (revision == null || item.roundNo >= revision.roundNo)) {
        revision = item;
      }
    }
    return revision;
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final task = widget.task;
    final revision = _latestRevision();
    final timeline = _timeline;
    final resumeNodeText =
        timeline != null && timeline.resumeNodeText.isNotEmpty
        ? timeline.resumeNodeText
        : task.resumeNodeText;
    final canResume = timeline?.canResume == true || task.canResume;
    final resuming = timeline?.resuming == true || task.resuming;
    final resumeRoundNo =
        timeline?.resumeRoundNo != null && timeline!.resumeRoundNo > 0
        ? timeline.resumeRoundNo
        : (task.roundNo <= 0 ? 1 : task.roundNo);

    return AlertDialog(
      backgroundColor: colors.panel,
      shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.lg),
      titlePadding: const EdgeInsets.fromLTRB(24, 22, 24, 0),
      contentPadding: const EdgeInsets.fromLTRB(24, 14, 24, 8),
      actionsPadding: const EdgeInsets.fromLTRB(24, 0, 24, 20),
      title: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Text(
                task.taskNo,
                style: textTheme.labelSmall?.copyWith(
                  fontFamily: AtsumeFonts.mono,
                ),
              ),
              const SizedBox(width: 10),
              StudioTag(
                label: task.statusLabel,
                tone: task.failed
                    ? StudioTagTone.danger
                    : task.finishedSuccessfully
                    ? StudioTagTone.accent
                    : StudioTagTone.neutral,
              ),
              if (canResume) ...<Widget>[
                const SizedBox(width: 8),
                StudioTag(
                  label: resuming ? '续跑中' : '可续跑',
                  tone: StudioTagTone.accent,
                ),
              ],
              const Spacer(),
              Text(
                studioTimeLabel(task.createTime),
                style: textTheme.labelSmall,
              ),
            ],
          ),
          const SizedBox(height: 8),
          Text(
            task.sourceScriptName.isNotEmpty
                ? task.sourceScriptName
                : task.targetHost,
            style: textTheme.titleMedium,
          ),
        ],
      ),
      content: SizedBox(
        width: 620,
        child: SingleChildScrollView(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              if (task.targetUrl.isNotEmpty)
                Text(
                  task.targetUrl,
                  style: textTheme.bodySmall?.copyWith(
                    fontFamily: AtsumeFonts.mono,
                    fontSize: 11,
                  ),
                ),
              const SizedBox(height: 16),
              if (timeline != null) ...<Widget>[
                StudioCallout(
                  title: timeline.conclusionText,
                  message: timeline.nextAction,
                  tone: timeline.failed
                      ? StudioCalloutTone.danger
                      : StudioCalloutTone.notice,
                ),
                if (canResume) ...<Widget>[
                  const SizedBox(height: 8),
                  Text(
                    '续跑点：$resumeNodeText · 复用第 $resumeRoundNo 轮脚本',
                    style: textTheme.bodySmall?.copyWith(
                      fontSize: 11.5,
                      color: colors.muted,
                    ),
                  ),
                ],
                const SizedBox(height: 18),
              ] else if (_loading)
                const Padding(
                  padding: EdgeInsets.symmetric(vertical: 28),
                  child: Center(
                    child: CircularProgressIndicator(strokeWidth: 1.6),
                  ),
                ),
              if (_error != null) ...<Widget>[
                StudioCallout(
                  title: '过程读取失败',
                  message: _error!,
                  tone: StudioCalloutTone.danger,
                ),
                const SizedBox(height: 10),
                OutlinedButton(
                  onPressed: () => unawaited(_load()),
                  child: const Text('重试'),
                ),
                const SizedBox(height: 14),
              ],
              if (timeline != null && timeline.rounds.isNotEmpty) ...<Widget>[
                Text('执行过程', style: textTheme.labelSmall),
                const SizedBox(height: 10),
                for (final round in timeline.rounds)
                  _TimelineRoundBlock(round: round),
              ] else if (timeline != null) ...<Widget>[
                Text(
                  timeline.running
                      ? '第 ${timeline.roundNo <= 0 ? 1 : timeline.roundNo} 轮 · ${_stageText(timeline.stage)}'
                      : '还没有可展示的执行记录',
                  style: textTheme.bodySmall,
                ),
              ],
              if (timeline == null && task.errorMessage.isNotEmpty) ...<Widget>[
                const SizedBox(height: 16),
                StudioCallout(
                  title: '没有通过',
                  message: task.errorMessage,
                  tone: StudioCalloutTone.danger,
                ),
              ],
              if (revision != null) ...<Widget>[
                const SizedBox(height: 22),
                Text(
                  '第 ${revision.roundNo} 轮检查结果',
                  style: textTheme.labelSmall,
                ),
                const SizedBox(height: 10),
                _CheckRow(label: '代码检查', status: revision.staticStatus),
                _CheckRow(label: '安全审核', status: revision.aiReviewStatus),
                _CheckRow(label: '试运行', status: revision.testStatus),
                _CheckRow(label: '分页检查', status: revision.paginationStatus),
                _CheckRow(label: '内容质量', status: revision.qualityStatus),
              ],
            ],
          ),
        ),
      ),
      actions: <Widget>[
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: const Text('关闭'),
        ),
        if (revision != null && revision.content.isNotEmpty)
          TextButton(
            onPressed: () => showScriptCodeDialog(
              context,
              title: '${revision.title} · 第 ${revision.roundNo} 轮',
              content: revision.content,
            ),
            child: const Text('查看脚本'),
          ),
        if (revision != null && revision.ready)
          FilledButton(
            onPressed: () async {
              final confirmed = await confirmStudioAction(
                context,
                title: '启用这份脚本？',
                message:
                    '启用后立即生效，回索引页或图库就能搜到。'
                    '如果与内置源同名，会替换内置版本，不会多出一个源。',
                confirmLabel: '启用',
              );
              if (!confirmed) {
                return;
              }
              try {
                await widget.controller.applyRevision(revision);
                if (context.mounted) {
                  Navigator.of(context).pop();
                  showStudioMessage(context, '已启用，现有结果立即可搜。');
                }
              } catch (error) {
                if (context.mounted) {
                  showStudioMessage(context, '启用失败：$error', error: true);
                }
              }
            },
            style: FilledButton.styleFrom(
              backgroundColor: colors.accent,
              foregroundColor: colors.onAccent,
              shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
            ),
            child: const Text('启用'),
          ),
      ],
    );
  }
}

String _stageText(String stage) => switch (stage) {
  'GENERATE' => '正在生成脚本',
  'STATIC' => '正在检查代码',
  'AI_REVIEW' => '正在安全审核',
  'TEST' => '正在试运行',
  'PAGINATION' => '正在检查翻页',
  'QUALITY' => '正在检查内容质量',
  'SUCCEEDED' => '已完成',
  'SUCCEEDED_WITH_WARNING' => '已完成，分页未验证',
  'FAILED' => '失败',
  'CANCELED' => '已取消',
  _ => '准备中',
};

/// 一轮的执行记录：轮次结论 + 该轮所有动作。
class _TimelineRoundBlock extends StatelessWidget {
  const _TimelineRoundBlock({required this.round});

  final StudioTimelineRound round;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final pagination = switch (round.paginationStatus) {
      'PASS' => ('分页通过', StudioTagTone.accent),
      'SKIPPED' => ('分页未验证', StudioTagTone.neutral),
      'FAIL' => ('分页未通过', StudioTagTone.danger),
      _ => ('', StudioTagTone.faint),
    };

    return Container(
      margin: const EdgeInsets.only(bottom: 14),
      padding: const EdgeInsets.fromLTRB(14, 12, 14, 8),
      decoration: BoxDecoration(
        color: colors.panel,
        borderRadius: AtsumeRadii.md,
        border: Border.all(color: colors.hairline),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Text(
                '第 ${round.roundNo} 轮 · ${round.conclusionText}',
                style: textTheme.labelMedium?.copyWith(fontSize: 12),
              ),
              const SizedBox(width: 8),
              if (pagination.$1.isNotEmpty)
                StudioTag(label: pagination.$1, tone: pagination.$2),
            ],
          ),
          const SizedBox(height: 8),
          for (final event in round.events) _TimelineEventRow(event: event),
        ],
      ),
    );
  }
}

/// 单个时间线动作：一行现象，技术细节默认折叠但可以展开。
class _TimelineEventRow extends StatefulWidget {
  const _TimelineEventRow({required this.event});

  final StudioTimelineEvent event;

  @override
  State<_TimelineEventRow> createState() => _TimelineEventRowState();
}

class _TimelineEventRowState extends State<_TimelineEventRow> {
  bool _expanded = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final event = widget.event;
    final color = event.failed
        ? colors.danger
        : event.running
        ? colors.accent
        : event.skipped
        ? colors.muted
        : colors.accent;

    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 5),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Container(
                width: 6,
                height: 6,
                margin: const EdgeInsets.only(top: 6),
                decoration: BoxDecoration(shape: BoxShape.circle, color: color),
              ),
              const SizedBox(width: 10),
              SizedBox(
                width: 74,
                child: Text(
                  _eventTime(event.createTime),
                  style: textTheme.labelSmall?.copyWith(
                    fontSize: 10,
                    fontFamily: AtsumeFonts.mono,
                    color: colors.muted,
                  ),
                ),
              ),
              SizedBox(
                width: 86,
                child: Text(
                  event.eventTypeText,
                  style: textTheme.labelSmall?.copyWith(
                    fontSize: 11,
                    color: colors.ink,
                  ),
                ),
              ),
              Expanded(
                child: Text(
                  event.summary.isEmpty
                      ? (event.running ? '进行中…' : '—')
                      : event.summary,
                  style: textTheme.bodySmall?.copyWith(
                    fontSize: 11.5,
                    color: event.failed ? colors.danger : colors.ink,
                  ),
                ),
              ),
              if (event.hasDetail)
                TextButton(
                  onPressed: () => setState(() => _expanded = !_expanded),
                  style: TextButton.styleFrom(
                    foregroundColor: colors.muted,
                    padding: const EdgeInsets.symmetric(horizontal: 6),
                    minimumSize: Size.zero,
                    tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                  ),
                  child: Text(
                    _expanded ? '收起细节' : '技术细节',
                    style: const TextStyle(fontSize: 10.5),
                  ),
                ),
            ],
          ),
          if (_expanded && event.hasDetail)
            Container(
              width: double.infinity,
              margin: const EdgeInsets.only(left: 16, top: 6, bottom: 4),
              padding: const EdgeInsets.all(10),
              decoration: BoxDecoration(
                color: colors.panel,
                borderRadius: AtsumeRadii.sm,
                border: Border.all(color: colors.hairline),
              ),
              child: SelectableText(
                event.detailJson,
                style: textTheme.bodySmall?.copyWith(
                  fontSize: 10.5,
                  fontFamily: AtsumeFonts.mono,
                  color: colors.muted,
                ),
              ),
            ),
        ],
      ),
    );
  }
}

String _eventTime(String raw) {
  final parsed = parseStudioTime(raw);
  if (parsed == null) {
    return '';
  }
  final local = parsed.toLocal();
  String two(int value) => value.toString().padLeft(2, '0');
  return '${two(local.hour)}:${two(local.minute)}:${two(local.second)}';
}

class _CheckRow extends StatelessWidget {
  const _CheckRow({required this.label, required this.status});

  final String label;
  final String status;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final passed = status == 'PASS' || status == 'SAFE';
    final skipped = status == 'SKIPPED';
    final failed =
        status == 'FAIL' ||
        status == 'LOW' ||
        status == 'UNSAFE' ||
        status == 'REJECT' ||
        status == 'ERROR';

    return Padding(
      padding: const EdgeInsets.only(bottom: 8),
      child: Row(
        children: <Widget>[
          SizedBox(
            width: 104,
            child: Text(
              label,
              style: textTheme.bodySmall?.copyWith(fontSize: 12),
            ),
          ),
          Text(
            status.isEmpty
                ? '未执行'
                : passed
                ? '通过'
                : skipped
                ? '未验证'
                : failed
                ? '未通过'
                : status,
            style: textTheme.bodySmall?.copyWith(
              fontSize: 12,
              color: passed
                  ? colors.accent
                  : failed
                  ? colors.danger
                  : colors.muted,
            ),
          ),
        ],
      ),
    );
  }
}

/// 只读脚本预览：修订详情和源码里的历史预览共用。
Future<void> showScriptCodeDialog(
  BuildContext context, {
  required String title,
  required String content,
}) {
  final colors = Theme.of(context).extension<AtsumeColors>()!;
  final size = MediaQuery.sizeOf(context);
  return showDialog<void>(
    context: context,
    builder: (dialogContext) => AlertDialog(
      backgroundColor: colors.panel,
      shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.lg),
      title: Text(title),
      content: SizedBox(
        width: math.min(760, size.width * 0.9),
        height: math.min(520, size.height * 0.78),
        child: Container(
          decoration: BoxDecoration(
            color: colors.ground,
            border: Border.all(color: colors.hairline),
            borderRadius: AtsumeRadii.md,
          ),
          padding: const EdgeInsets.all(14),
          child: SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            child: SingleChildScrollView(
              child: SelectableText(
                content,
                style: TextStyle(
                  fontFamily: AtsumeFonts.mono,
                  fontSize: 12,
                  height: 1.5,
                  color: colors.ink,
                ),
              ),
            ),
          ),
        ),
      ),
      actions: <Widget>[
        TextButton(
          onPressed: () => Navigator.of(dialogContext).pop(),
          child: const Text('关闭'),
        ),
      ],
    ),
  );
}
