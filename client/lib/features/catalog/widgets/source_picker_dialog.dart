import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../controller/work_detail_controller.dart';
import '../model/work_models.dart';
import 'verification_dialog.dart';

/// 弹窗返回的选择：哪个来源里的第几集。
///
/// `episodeIndex` 是 `source.units` 里的位置；没有剧集时固定为 0。
class SourceSelection {
  const SourceSelection({required this.source, required this.episodeIndex});

  final SourceProbe source;
  final int episodeIndex;
}

/// 选源弹窗。
///
/// 打开即开始流式探测；用户展开某个来源后，点具体某一集进入放映。
class SourcePickerDialog extends StatefulWidget {
  const SourcePickerDialog({
    super.key,
    required this.controller,
    required this.title,
  });

  final WorkDetailController controller;
  final String title;

  @override
  State<SourcePickerDialog> createState() => _SourcePickerDialogState();
}

class _SourcePickerDialogState extends State<SourcePickerDialog> {
  String? _expanded;

  @override
  void initState() {
    super.initState();
    widget.controller.addListener(_onProbeChanged);
    widget.controller.startProbe();
  }

  /// 第一个可用来源到达时自动展开，省一次点击。
  void _onProbeChanged() {
    if (!mounted || _expanded != null) {
      return;
    }
    for (final probe in widget.controller.probes) {
      if (probe.isReady && probe.hasEntries) {
        setState(() => _expanded = probe.sourceName);
        return;
      }
    }
  }

  @override
  void dispose() {
    widget.controller.removeListener(_onProbeChanged);
    widget.controller.cancelProbe();
    super.dispose();
  }

  /// 让用户在本机浏览器里完成验证；成功后重新探测全部来源。
  Future<void> _verify(SourceProbe probe) async {
    if (probe.verifySource.isEmpty || probe.verifyUrl.isEmpty) {
      return;
    }
    final verified = await showDialog<bool>(
      context: context,
      barrierDismissible: false,
      barrierColor: const Color(0x66000000),
      builder: (context) => VerificationDialog(
        controller: widget.controller,
        source: probe.verifySource,
        url: probe.verifyUrl,
        sourceLabel: probe.sourceName.isEmpty
            ? probe.verifySource
            : probe.sourceName,
      ),
    );
    if (verified == true && mounted) {
      setState(() => _expanded = null);
      widget.controller.restartProbe();
    }
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Dialog(
      backgroundColor: colors.panel,
      insetPadding: const EdgeInsets.all(24),
      shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
      child: SizedBox(
        width: 620,
        child: ListenableBuilder(
          listenable: widget.controller,
          builder: (context, _) {
            final probes = widget.controller.probes;
            final readyCount = probes
                .where((item) => item.isReady && item.hasEntries)
                .length;

            return Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Container(
                  padding: const EdgeInsets.fromLTRB(24, 18, 12, 16),
                  decoration: BoxDecoration(
                    border: Border(bottom: BorderSide(color: colors.hairline)),
                  ),
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: <Widget>[
                            Text('选择播放源', style: textTheme.titleMedium),
                            const SizedBox(height: 4),
                            Text(
                              '「${widget.title}」· '
                              '${widget.controller.probing ? '正在探测' : '$readyCount 条结果'}',
                              style: textTheme.bodySmall,
                            ),
                          ],
                        ),
                      ),
                      IconButton(
                        onPressed: () => Navigator.of(context).pop(),
                        tooltip: '关闭',
                        icon: Icon(Icons.close, size: 18, color: colors.muted),
                        padding: EdgeInsets.zero,
                        constraints: const BoxConstraints.tightFor(
                          width: 32,
                          height: 32,
                        ),
                        style: IconButton.styleFrom(
                          shape: const RoundedRectangleBorder(
                            borderRadius: AtsumeRadii.md,
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
                ConstrainedBox(
                  constraints: const BoxConstraints(maxHeight: 420),
                  child: SingleChildScrollView(
                    padding: const EdgeInsets.fromLTRB(24, 8, 24, 12),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        if (probes.isEmpty && widget.controller.probing)
                          Padding(
                            padding: const EdgeInsets.symmetric(vertical: 22),
                            child: Text(
                              '正在向已配置的来源查询播放地址…',
                              style: textTheme.bodySmall,
                            ),
                          ),
                        for (final probe in probes)
                          _SourceEntry(
                            probe: probe,
                            expanded: _expanded == probe.sourceName,
                            onToggle: probe.isReady && probe.hasEntries
                                ? () => setState(() {
                                    _expanded = _expanded == probe.sourceName
                                        ? null
                                        : probe.sourceName;
                                  })
                                : null,
                            onVerify: probe.requiresVerification
                                ? () => unawaited(_verify(probe))
                                : null,
                            onPick: (index) => Navigator.of(context).pop(
                              SourceSelection(
                                source: probe,
                                episodeIndex: index,
                              ),
                            ),
                          ),
                        if (widget.controller.probeError != null)
                          Padding(
                            padding: const EdgeInsets.symmetric(vertical: 14),
                            child: Text(
                              widget.controller.probeError!,
                              style: textTheme.bodySmall?.copyWith(
                                color: colors.danger,
                              ),
                            ),
                          ),
                        if (widget.controller.probeDone &&
                            probes.isNotEmpty &&
                            !widget.controller.hasReadySource)
                          Padding(
                            padding: const EdgeInsets.only(top: 10),
                            child: Text(
                              widget.controller.hasVerificationSource
                                  ? '这个来源需要先在本机浏览器里完成人机验证。点击“需要验证”的来源即可开始。'
                                  : '这次探测里没有可用来源。可以重新探测，或换一部作品。',
                              style: textTheme.bodySmall,
                            ),
                          ),
                      ],
                    ),
                  ),
                ),
                Container(
                  padding: const EdgeInsets.fromLTRB(24, 12, 24, 14),
                  decoration: BoxDecoration(
                    border: Border(top: BorderSide(color: colors.hairline)),
                  ),
                  child: Row(
                    children: <Widget>[
                      Expanded(
                        child: Text(
                          '点击某一集进入放映；需要验证的来源会打开本机浏览器窗口。',
                          style: textTheme.labelSmall,
                        ),
                      ),
                      if (widget.controller.probeDone ||
                          widget.controller.probeError != null)
                        TextButton(
                          onPressed: widget.controller.startProbe,
                          style: TextButton.styleFrom(
                            foregroundColor: colors.accent,
                            padding: const EdgeInsets.symmetric(
                              horizontal: 10,
                              vertical: 6,
                            ),
                            minimumSize: Size.zero,
                            tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                            textStyle: textTheme.bodySmall,
                          ),
                          child: const Text('重新探测'),
                        ),
                      const SizedBox(width: 6),
                      TextButton(
                        onPressed: () => Navigator.of(context).pop(),
                        style: TextButton.styleFrom(
                          foregroundColor: colors.ink,
                          padding: const EdgeInsets.symmetric(
                            horizontal: 12,
                            vertical: 6,
                          ),
                          minimumSize: Size.zero,
                          tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                          textStyle: textTheme.bodySmall,
                        ),
                        child: const Text('取消'),
                      ),
                    ],
                  ),
                ),
              ],
            );
          },
        ),
      ),
    );
  }
}

class _SourceEntry extends StatelessWidget {
  const _SourceEntry({
    required this.probe,
    required this.expanded,
    required this.onToggle,
    required this.onVerify,
    required this.onPick,
  });

  final SourceProbe probe;
  final bool expanded;
  final VoidCallback? onToggle;
  final VoidCallback? onVerify;
  final ValueChanged<int> onPick;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final clickable = onToggle != null || onVerify != null;

    final statusColor = probe.requiresVerification
        ? colors.accent
        : probe.isReady
        ? (probe.hasEntries ? colors.accent : colors.muted)
        : probe.isFailed
        ? colors.danger
        : colors.muted;

    final statusText = probe.requiresVerification
        ? '需要验证'
        : probe.isReady
        ? (probe.hasEntries ? '可播放' : '无结果')
        : probe.isFailed
        ? '检索失败'
        : '探测中';

    return Container(
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: colors.hairline)),
      ),
      child: Column(
        children: <Widget>[
          InkWell(
            onTap: probe.requiresVerification ? onVerify : onToggle,
            hoverColor: clickable ? colors.ground : Colors.transparent,
            borderRadius: AtsumeRadii.md,
            child: Padding(
              padding: const EdgeInsets.symmetric(vertical: 12, horizontal: 2),
              child: Row(
                children: <Widget>[
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      mainAxisSize: MainAxisSize.min,
                      children: <Widget>[
                        Text(
                          probe.sourceName.isEmpty ? '未知来源' : probe.sourceName,
                          style: textTheme.titleMedium?.copyWith(
                            fontSize: 14.5,
                          ),
                        ),
                        // 不同站点的中文译名可能和 Bangumi 不一致，把来源实际命中的
                        // 作品名放在这里，让用户自己确认选的是不是同一部。
                        if (probe.workTitle.isNotEmpty) ...<Widget>[
                          const SizedBox(height: 3),
                          Text(
                            probe.workTitle,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: textTheme.bodySmall?.copyWith(
                              fontSize: 12,
                              color: colors.muted,
                            ),
                          ),
                        ],
                      ],
                    ),
                  ),
                  const SizedBox(width: 12),
                  Text(
                    statusText,
                    style: textTheme.labelMedium?.copyWith(color: statusColor),
                  ),
                  if (probe.requiresVerification) ...<Widget>[
                    const SizedBox(width: 6),
                    TextButton(
                      onPressed: onVerify,
                      style: TextButton.styleFrom(
                        foregroundColor: colors.accent,
                        padding: const EdgeInsets.symmetric(
                          horizontal: 8,
                          vertical: 4,
                        ),
                        minimumSize: Size.zero,
                        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                        textStyle: textTheme.labelMedium,
                      ),
                      child: const Text('去验证'),
                    ),
                  ] else if (clickable) ...<Widget>[
                    const SizedBox(width: 6),
                    Icon(
                      expanded ? Icons.expand_less : Icons.expand_more,
                      size: 18,
                      color: colors.muted,
                    ),
                  ],
                ],
              ),
            ),
          ),
          if (expanded)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: Column(
                children: <Widget>[
                  if (probe.units.isNotEmpty)
                    for (var i = 0; i < probe.units.length; i++)
                      _EpisodeRow(
                        label: probe.units[i].label,
                        onPlay: () => onPick(i),
                      )
                  else
                    for (final resource in probe.resources.where(
                      (item) => item.kind == 'WATCH' && item.url.isNotEmpty,
                    ))
                      _EpisodeRow(
                        label: resource.quality.isEmpty
                            ? '正片'
                            : '正片 · ${resource.quality}',
                        onPlay: () => onPick(0),
                      ),
                ],
              ),
            ),
          if (probe.isFailed && probe.message.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(bottom: 10),
              child: Align(
                alignment: Alignment.centerLeft,
                child: Text(
                  probe.message,
                  style: textTheme.bodySmall?.copyWith(
                    fontSize: 11.5,
                    color: colors.muted,
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}

class _EpisodeRow extends StatelessWidget {
  const _EpisodeRow({required this.label, required this.onPlay});

  final String label;
  final VoidCallback onPlay;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return InkWell(
      onTap: onPlay,
      hoverColor: colors.ground,
      borderRadius: AtsumeRadii.md,
      child: Container(
        padding: const EdgeInsets.fromLTRB(14, 10, 8, 10),
        decoration: BoxDecoration(
          borderRadius: AtsumeRadii.md,
          border: Border(top: BorderSide(color: colors.hairline)),
        ),
        child: Row(
          children: <Widget>[
            Expanded(
              child: Text(
                label,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: textTheme.bodyMedium?.copyWith(fontSize: 13),
              ),
            ),
            const SizedBox(width: 12),
            Icon(Icons.play_arrow, size: 20, color: colors.accent),
          ],
        ),
      ),
    );
  }
}
