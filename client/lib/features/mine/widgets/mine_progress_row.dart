import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../model/mine_models.dart';
import 'mine_cover_thumb.dart';
import 'mine_formatters.dart';

class MineProgressRow extends StatefulWidget {
  const MineProgressRow({
    super.key,
    required this.entry,
    required this.onOpen,
    required this.onDelete,
  });

  final ProgressEntry entry;
  final VoidCallback onOpen;
  final VoidCallback onDelete;

  @override
  State<MineProgressRow> createState() => _ProgressRowState();
}

class _ProgressRowState extends State<MineProgressRow> {
  bool _hovered = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final entry = widget.entry;
    final meta = <String>[
      entry.typeLabel,
      if (entry.unitLabel.isNotEmpty) entry.unitLabel,
      if (entry.sourceName.isNotEmpty) entry.sourceName,
    ];
    final progressText = _progressText(entry);

    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => setState(() => _hovered = true),
      onExit: (_) => setState(() => _hovered = false),
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: widget.onOpen,
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 12),
          decoration: BoxDecoration(
            border: Border(bottom: BorderSide(color: colors.hairline)),
          ),
          child: Row(
            children: <Widget>[
              ClipRRect(
                borderRadius: AtsumeRadii.sm,
                child: SizedBox(
                  width: 62,
                  height: 84,
                  child: MineCoverThumb(
                    url: entry.coverUrl,
                    label: entry.typeLabel,
                  ),
                ),
              ),
              const SizedBox(width: 16),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      entry.title.isEmpty ? '未命名作品' : entry.title,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.titleMedium?.copyWith(
                        fontSize: 15,
                        color: _hovered ? colors.accent : colors.ink,
                      ),
                    ),
                    const SizedBox(height: 6),
                    Text(
                      meta.join(' · '),
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.labelMedium?.copyWith(
                        fontSize: 11.5,
                        color: colors.muted,
                      ),
                    ),
                    if (progressText.isNotEmpty) ...<Widget>[
                      const SizedBox(height: 8),
                      Row(
                        children: <Widget>[
                          SizedBox(
                            width: 160,
                            child: ClipRRect(
                              borderRadius: AtsumeRadii.pill,
                              child: LinearProgressIndicator(
                                value: _progressValue(entry),
                                minHeight: 3,
                                backgroundColor: colors.hairline,
                                valueColor: AlwaysStoppedAnimation<Color>(
                                  colors.accent,
                                ),
                              ),
                            ),
                          ),
                          const SizedBox(width: 10),
                          Text(
                            progressText,
                            style: textTheme.labelMedium?.copyWith(
                              fontSize: 10.5,
                              color: colors.muted,
                            ),
                          ),
                        ],
                      ),
                    ],
                  ],
                ),
              ),
              const SizedBox(width: 16),
              Text(
                formatTime(entry.updateTime),
                style: textTheme.labelMedium?.copyWith(
                  fontSize: 10.5,
                  color: colors.muted,
                ),
              ),
              const SizedBox(width: 12),
              IconButton(
                onPressed: widget.onDelete,
                tooltip: '删除这条记录',
                icon: Icon(Icons.delete_outline, size: 18, color: colors.muted),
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

  String _progressText(ProgressEntry entry) {
    final position = entry.positionSeconds;
    final duration = entry.durationSeconds;
    if (position == null || position <= 0) {
      return '';
    }
    final left = formatDuration(position);
    if (duration == null || duration <= 0) {
      return '看到 $left';
    }
    return '看到 $left / ${formatDuration(duration)}';
  }

  double? _progressValue(ProgressEntry entry) {
    final position = entry.positionSeconds;
    final duration = entry.durationSeconds;
    if (position == null || duration == null || duration <= 0) {
      return null;
    }
    return (position / duration).clamp(0.0, 1.0);
  }
}
