import 'package:material_ui/material_ui.dart';

import '../../design/tokens.dart';

/// 筛选栏里的一个类型选项。
///
/// 用中立的选项对象代替具体的 `WorkType` / `GalleryType`，
/// 让公共组件不依赖任何一个 feature 的模型。
@immutable
class FilterRailChoice {
  const FilterRailChoice({
    required this.label,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final bool selected;
  final VoidCallback onTap;
}

/// 筛选栏里的一个来源选项。
@immutable
class FilterRailSource {
  const FilterRailSource({required this.name, required this.displayName});

  /// 用于和 [NexusFilterRail.selectedSource] 比较的稳定标识。
  final String name;

  /// 展示给用户的来源名称。
  final String displayName;
}

/// 搜索页与图库页共用的左侧筛选栏。
///
/// 两处原先各有一份几乎相同的实现，差别只在宽度和来源错误提示。
/// 宽度作为参数保留原值，错误提示只在传入 [sourcesError] 时出现。
class NexusFilterRail extends StatelessWidget {
  const NexusFilterRail({
    super.key,
    required this.width,
    required this.typeChoices,
    required this.sources,
    required this.selectedSource,
    required this.sourcesLoading,
    required this.onSourceChanged,
    this.sourcesError,
    this.onRetrySources,
  });

  final double width;
  final List<FilterRailChoice> typeChoices;
  final List<FilterRailSource> sources;
  final String? selectedSource;
  final bool sourcesLoading;
  final ValueChanged<String?> onSourceChanged;
  final String? sourcesError;
  final VoidCallback? onRetrySources;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return SizedBox(
      width: width,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text('类型', style: textTheme.labelSmall),
          const SizedBox(height: 8),
          for (final choice in typeChoices)
            _RailButton(
              label: choice.label,
              selected: choice.selected,
              onTap: choice.onTap,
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
