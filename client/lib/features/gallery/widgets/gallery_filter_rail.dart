import 'package:material_ui/material_ui.dart';

import '../../catalog/model/work_models.dart' show CatalogSource;
import '../../shared/filter_rail.dart';
import '../model/gallery_models.dart';

/// 图库左侧筛选：内容类型与来源。
///
/// 具体布局由 [AtsumeFilterRail] 统一实现，这里只做图库类型到中立选项的映射。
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
    return AtsumeFilterRail(
      // 图库页筛选栏的原始宽度，抽公共组件时保持不变。
      width: 168,
      typeChoices: <FilterRailChoice>[
        for (final item in GalleryType.values)
          FilterRailChoice(
            label: item.label,
            selected: item == type,
            onTap: () => onTypeChanged(item),
          ),
      ],
      sources: <FilterRailSource>[
        for (final source in sources)
          FilterRailSource(name: source.name, displayName: source.displayName),
      ],
      selectedSource: selectedSource,
      sourcesLoading: sourcesLoading,
      sourcesError: sourcesError,
      onRetrySources: onRetrySources,
      onSourceChanged: onSourceChanged,
    );
  }
}
