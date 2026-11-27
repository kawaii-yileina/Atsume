import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../controller/studio_controller.dart';
import '../model/studio_models.dart';
import 'studio_common.dart';

/// 来源健康详情：先看结论，再看三个阶段的次数和最近一次失败原因。
Future<void> showSourceHealthSheet(
  BuildContext context, {
  required StudioController controller,
  required StudioSource source,
}) {
  return showDialog<void>(
    context: context,
    builder: (dialogContext) =>
        _SourceHealthDialog(controller: controller, source: source),
  );
}

class _SourceHealthDialog extends StatefulWidget {
  const _SourceHealthDialog({required this.controller, required this.source});

  final StudioController controller;
  final StudioSource source;

  @override
  State<_SourceHealthDialog> createState() => _SourceHealthDialogState();
}

class _SourceHealthDialogState extends State<_SourceHealthDialog> {
  StudioHealth? _health;
  bool _loading = true;
  bool _resetting = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    unawaited(_load());
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final health = await widget.controller.readSourceHealth(
        widget.source.scriptName,
      );
      if (!mounted) {
        return;
      }
      setState(() {
        _health = health;
        _loading = false;
      });
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _error = '$error';
        _loading = false;
      });
    }
  }

  Future<void> _reset() async {
    final confirmed = await confirmStudioAction(
      context,
      title: '重置这个源的健康状态？',
      message: '会清空连续失败次数和最近失败原因，不会修改脚本内容。',
      confirmLabel: '重置',
    );
    if (!confirmed || !mounted) {
      return;
    }
    setState(() => _resetting = true);
    try {
      final health = await widget.controller.resetSourceHealth(
        widget.source.scriptName,
      );
      if (!mounted) {
        return;
      }
      setState(() => _health = health);
      showStudioMessage(context, '健康状态已重置。');
    } catch (error) {
      if (mounted) {
        showStudioMessage(context, '重置失败：$error', error: true);
      }
    } finally {
      if (mounted) {
        setState(() => _resetting = false);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final source = widget.source;
    final health = _health;
    final hasRecord = health != null && !health.healthy;

    return AlertDialog(
      backgroundColor: colors.panel,
      shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.lg),
      titlePadding: const EdgeInsets.fromLTRB(24, 22, 24, 0),
      contentPadding: const EdgeInsets.fromLTRB(24, 16, 24, 8),
      actionsPadding: const EdgeInsets.fromLTRB(16, 0, 16, 14),
      title: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            source.displayName.isEmpty ? source.scriptName : source.displayName,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: textTheme.titleMedium?.copyWith(
              fontSize: 16,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 5),
          Text(
            '${source.typeLabel} · ${source.scriptName}',
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: textTheme.labelSmall?.copyWith(
              fontSize: 11,
              color: colors.muted,
              fontFamily: AtsumeFonts.mono,
            ),
          ),
        ],
      ),
      content: SizedBox(
        width: 460,
        child: _loading
            ? const Padding(
                padding: EdgeInsets.symmetric(vertical: 40),
                child: Center(
                  child: CircularProgressIndicator(strokeWidth: 1.6),
                ),
              )
            : _error != null
            ? _ErrorState(message: _error!, onRetry: () => unawaited(_load()))
            : health == null
            ? const SizedBox.shrink()
            : _HealthBody(health: health),
      ),
      actions: <Widget>[
        TextButton(
          onPressed: _resetting ? null : () => Navigator.of(context).pop(),
          child: const Text('关闭'),
        ),
        TextButton(
          onPressed: hasRecord && !_resetting
              ? () => unawaited(_reset())
              : null,
          style: TextButton.styleFrom(foregroundColor: colors.accent),
          child: _resetting
              ? const SizedBox(
                  width: 14,
                  height: 14,
                  child: CircularProgressIndicator(strokeWidth: 1.6),
                )
              : const Text('重置健康状态'),
        ),
      ],
    );
  }
}

class _HealthBody extends StatelessWidget {
  const _HealthBody({required this.health});

  final StudioHealth health;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final tone = health.healthy ? colors.muted : colors.danger;
    final lastFailure = health.lastFailureTime;
    final lastSuccess = health.lastSuccessTime;

    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Container(
              width: 7,
              height: 7,
              decoration: BoxDecoration(color: tone, shape: BoxShape.circle),
            ),
            const SizedBox(width: 8),
            Text(
              health.statusLabel,
              style: textTheme.bodyMedium?.copyWith(
                fontSize: 13.5,
                fontWeight: FontWeight.w600,
                color: tone,
              ),
            ),
            const Spacer(),
            Text(
              lastSuccess == null
                  ? '还没有成功记录'
                  : '上次成功 ${_relativeTime(lastSuccess)}',
              style: textTheme.labelSmall?.copyWith(
                fontSize: 11,
                color: colors.muted,
              ),
            ),
          ],
        ),
        const SizedBox(height: 18),
        _StageRow(
          label: '搜索',
          detail: '决定这个源是否会在结果里出现',
          count: health.searchFailureCount,
        ),
        _StageRow(
          label: '详情',
          detail: '作品页、章节和剧集列表',
          count: health.detailFailureCount,
        ),
        _StageRow(
          label: '播放解析',
          detail: '从详情里取播放地址并探测可用性',
          count: health.playbackFailureCount,
        ),
        if (lastFailure != null) ...<Widget>[
          const SizedBox(height: 18),
          Container(
            width: double.infinity,
            padding: const EdgeInsets.fromLTRB(14, 12, 14, 13),
            decoration: BoxDecoration(
              color: colors.ground,
              border: Border.all(color: colors.hairline),
              borderRadius: AtsumeRadii.md,
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  '最近失败 · ${health.stageLabel} · ${health.kindLabel}',
                  style: textTheme.bodySmall?.copyWith(
                    fontSize: 12,
                    fontWeight: FontWeight.w600,
                  ),
                ),
                const SizedBox(height: 5),
                Text(
                  health.lastFailureReason.isEmpty
                      ? '没有记录到具体原因，可以打开日志目录查看。'
                      : health.lastFailureReason,
                  style: textTheme.bodySmall?.copyWith(
                    fontSize: 12,
                    height: 1.55,
                    color: colors.muted,
                  ),
                ),
                const SizedBox(height: 6),
                Text(
                  _relativeTime(lastFailure),
                  style: textTheme.labelSmall?.copyWith(
                    fontSize: 10.5,
                    color: colors.muted,
                  ),
                ),
              ],
            ),
          ),
        ],
        if (health.verificationPending) ...<Widget>[
          const SizedBox(height: 12),
          Text(
            '这个源最近一次失败是人机验证，不计入失败次数。完成验证后重新搜索即可。',
            style: textTheme.bodySmall?.copyWith(
              fontSize: 12,
              height: 1.55,
              color: colors.accent,
            ),
          ),
        ],
      ],
    );
  }
}

class _StageRow extends StatelessWidget {
  const _StageRow({
    required this.label,
    required this.detail,
    required this.count,
  });

  final String label;
  final String detail;
  final int count;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 7),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          SizedBox(
            width: 78,
            child: Text(
              label,
              style: textTheme.bodySmall?.copyWith(fontSize: 12.5),
            ),
          ),
          Expanded(
            child: Text(
              detail,
              style: textTheme.labelSmall?.copyWith(
                fontSize: 11,
                color: colors.muted,
              ),
            ),
          ),
          const SizedBox(width: 12),
          Text(
            count == 0 ? '正常' : '连续失败 $count 次',
            style: textTheme.bodySmall?.copyWith(
              fontSize: 11.5,
              color: count == 0 ? colors.muted : colors.danger,
            ),
          ),
        ],
      ),
    );
  }
}

class _ErrorState extends StatelessWidget {
  const _ErrorState({required this.message, required this.onRetry});

  final String message;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 24),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          Text(
            '健康详情读取失败',
            style: textTheme.bodyMedium?.copyWith(fontSize: 13.5),
          ),
          const SizedBox(height: 6),
          Text(
            message,
            textAlign: TextAlign.center,
            style: textTheme.labelSmall?.copyWith(
              fontSize: 11,
              color: colors.muted,
            ),
          ),
          const SizedBox(height: 12),
          OutlinedButton(onPressed: onRetry, child: const Text('重试')),
        ],
      ),
    );
  }
}

String _relativeTime(DateTime time) {
  final local = time.toLocal();
  final diff = DateTime.now().difference(local);
  if (diff.isNegative) {
    return '刚刚';
  }
  if (diff.inMinutes < 1) {
    return '刚刚';
  }
  if (diff.inMinutes < 60) {
    return '${diff.inMinutes} 分钟前';
  }
  if (diff.inHours < 24) {
    return '${diff.inHours} 小时前';
  }
  if (diff.inDays < 7) {
    return '${diff.inDays} 天前';
  }
  final month = local.month.toString().padLeft(2, '0');
  final day = local.day.toString().padLeft(2, '0');
  final hour = local.hour.toString().padLeft(2, '0');
  final minute = local.minute.toString().padLeft(2, '0');
  return '$month-$day $hour:$minute';
}
