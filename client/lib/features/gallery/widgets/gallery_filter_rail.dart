import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../../catalog/model/work_models.dart' show CatalogSource;
import '../model/gallery_models.dart';

/// 图库左侧筛选：内容类型与来源。
class GalleryFilterRail extends StatelessWidget {
  const GalleryFilterRail({
    super.key,
    required this.type,
    required this.sources,
    required this.selectedSource,
    required this.sourcesLoading,
    required this.onTypeChanged,
    required this.onSourceChanged,
    this.sourcesError,
    this.onRetrySources,
  });

  final GalleryType type;
  final List<CatalogSource> sources;
  final String? selectedSource;
  final bool sourcesLoading;
  final String? sourcesError;
  final VoidCallback? onRetrySources;
  final ValueChanged<GalleryType> onTypeChanged;
  final ValueChanged<String?> onSourceChanged;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return SizedBox(
      width: 168,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text('类型', style: textTheme.labelSmall),
          const SizedBox(height: 8),
          for (final item in GalleryType.values)
            _RailButton(
              label: item.label,
              selected: item == type,
              onTap: () => onTypeChanged(item),
            ),
          const SizedBox(height: 22),
          Container(height: 1, color: colors.hairline),
          const SizedBox(height: 20),
          Text('来源', style: textTheme.labelSmall),
          const SizedBox(height: 8),
          if (sourcesLoading)
            Padding(
              padding: const EdgeInsets.only(left: 10, top: 6),
              child: Text('读取中…', style: textTheme.bodySmall),
            )
          else if (sourcesError != null)
            Padding(
              padding: const EdgeInsets.only(left: 10, top: 6),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text(
                    '来源读取失败',
                    style: textTheme.bodySmall?.copyWith(color: colors.danger),
                  ),
                  const SizedBox(height: 4),
                  InkWell(
                    onTap: onRetrySources,
                    child: Padding(
                      padding: const EdgeInsets.symmetric(vertical: 3),
                      child: Text(
                        '重试',
                        style: textTheme.bodySmall?.copyWith(
                          color: colors.accent,
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            )
          else if (sources.isEmpty)
            Padding(
              padding: const EdgeInsets.only(left: 10, top: 6),
              child: Text(
                '暂无可用来源',
                style: textTheme.bodySmall?.copyWith(color: colors.muted),
              ),
            )
          else ...<Widget>[
            _RailButton(
              label: '全部来源',
              selected: selectedSource == null,
              onTap: () => onSourceChanged(null),
            ),
            for (final source in sources)
              _RailButton(
                label: source.displayName,
                selected: selectedSource == source.name,
                onTap: () => onSourceChanged(source.name),
              ),
          ],
        ],
      ),
    );
  }
}

class _RailButton extends StatelessWidget {
  const _RailButton({
    required this.label,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return InkWell(
      onTap: onTap,
      hoverColor: colors.hairline.withValues(alpha: 0.45),
      borderRadius: NexusRadii.md,
      child: AnimatedContainer(
        duration: NexusDurations.fast,
        width: double.infinity,
        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 7),
        decoration: BoxDecoration(
          color: selected
              ? colors.accent.withValues(alpha: 0.10)
              : Colors.transparent,
          borderRadius: NexusRadii.md,
        ),
        child: Text(
          label,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: textTheme.bodyMedium?.copyWith(
            fontSize: 12.5,
            color: selected ? colors.accent : colors.muted,
          ),
        ),
      ),
    );
  }
}
