import 'package:material_ui/material_ui.dart';

import '../../../core/image/atsume_image.dart';
import '../../../design/tokens.dart';
import '../../mine/model/mine_models.dart';

/// 继续观看：最近看过的番剧，最多 4 条。
///
/// 固定排成不超过四列，不做横向滚动；宽窗口一行放完，窄窗口自动折行。
class DiscoverContinueRow extends StatelessWidget {
  const DiscoverContinueRow({
    super.key,
    required this.items,
    required this.onOpen,
  });

  final List<ProgressEntry> items;
  final ValueChanged<ProgressEntry> onOpen;

  @override
  Widget build(BuildContext context) {
    if (items.isEmpty) {
      return const SizedBox.shrink();
    }
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            Text('继续观看', style: textTheme.titleMedium?.copyWith(fontSize: 14)),
            const SizedBox(width: 10),
            Text(
              '接着上次看到的位置',
              style: textTheme.labelSmall?.copyWith(
                fontSize: 11,
                color: colors.muted,
              ),
            ),
          ],
        ),
        const SizedBox(height: 10),
        LayoutBuilder(
          builder: (context, constraints) {
            final columns = constraints.maxWidth >= 980
                ? 4
                : (constraints.maxWidth >= 620 ? 2 : 1);
            const gap = 16.0;
            final width =
                (constraints.maxWidth - gap * (columns - 1)) / columns;
            return Wrap(
              spacing: gap,
              runSpacing: 10,
              children: <Widget>[
                for (final item in items)
                  SizedBox(
                    width: width,
                    child: _ContinueCard(
                      entry: item,
                      onTap: () => onOpen(item),
                    ),
                  ),
              ],
            );
          },
        ),
      ],
    );
  }
}

class _ContinueCard extends StatelessWidget {
  const _ContinueCard({required this.entry, required this.onTap});

  final ProgressEntry entry;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return InkWell(
      onTap: onTap,
      borderRadius: AtsumeRadii.md,
      hoverColor: colors.accent.withValues(alpha: 0.04),
      child: Padding(
        padding: const EdgeInsets.all(4),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            SizedBox(
              width: 52,
              height: 78,
              child: ClipRRect(
                borderRadius: AtsumeRadii.sm,
                child: entry.coverUrl.isEmpty
                    ? ColoredBox(color: colors.panel)
                    : AtsumeImage(
                        entry.coverUrl,
                        placeholder: ColoredBox(color: colors.panel),
                        errorWidget: ColoredBox(color: colors.panel),
                      ),
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  const SizedBox(height: 2),
                  Text(
                    entry.title.isEmpty ? '未命名作品' : entry.title,
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    style: textTheme.bodyMedium?.copyWith(
                      fontSize: 12.5,
                      height: 1.35,
                      fontWeight: FontWeight.w500,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    _statusText(entry),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: textTheme.labelSmall?.copyWith(
                      fontSize: 10.5,
                      color: colors.muted,
                    ),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  /// 集数与进度合并成一行；没有播放位置时只显示“看到第几集”。
  String _statusText(ProgressEntry entry) {
    final unit = entry.unitLabel;
    final position = entry.positionSeconds;
    if (position == null || position <= 0) {
      return unit.isEmpty ? '继续观看' : unit;
    }
    final left = _format(position);
    if (entry.durationSeconds == null || entry.durationSeconds! <= 0) {
      return '$unit · 看到 $left';
    }
    return '$unit · 看到 $left / ${_format(entry.durationSeconds!)}';
  }

  String _format(int seconds) {
    final minutes = seconds ~/ 60;
    final rest = seconds % 60;
    if (minutes >= 60) {
      return '${minutes ~/ 60}:${(minutes % 60).toString().padLeft(2, '0')}:'
          '${rest.toString().padLeft(2, '0')}';
    }
    return '$minutes:${rest.toString().padLeft(2, '0')}';
  }
}
