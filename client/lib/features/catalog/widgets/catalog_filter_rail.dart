import 'package:material_ui/material_ui.dart';

import '../../shared/filter_rail.dart';
import '../model/work_models.dart';

/// 搜索页左侧筛选：内容类型与来源。
///
/// 不展示假的年份/数量；后端没有提供的筛选条件不画。
/// 具体布局由 [AtsumeFilterRail] 统一实现，这里只做作品类型到中立选项的映射。
class CatalogFilterRail extends StatelessWidget {
  const CatalogFilterRail({
    super.key,
    required this.type,
    required this.sources,
    required this.selectedSource,
    required this.sourcesLoading,
    required this.onTypeChanged,
    required this.onSourceChanged,
  });

  final WorkType type;
  final List<CatalogSource> sources;
  final String? selectedSource;
  final bool sourcesLoading;
  final ValueChanged<WorkType> onTypeChanged;
  final ValueChanged<String?> onSourceChanged;

  @override
  Widget build(BuildContext context) {
    return AtsumeFilterRail(
      // 搜索页筛选栏的原始宽度，抽公共组件时保持不变。
      width: 176,
      typeChoices: <FilterRailChoice>[
        for (final item in WorkType.visible)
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
      onSourceChanged: onSourceChanged,
    );
  }
}
