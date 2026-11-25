import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/settings/app_settings.dart';
import '../catalog/search_page.dart';
import '../discover/discover_page.dart';
import '../gallery/gallery_page.dart';
import '../mine/mine_page.dart';
import '../studio/studio_page.dart';
import 'site_top_bar.dart';

/// 站点工作区：在发现、索引、图库、脚本工坊与我的之间切换。
///
/// 默认用 [IndexedStack] 保留已打开页面的状态，切回来不用重新输入；
/// 页面只在第一次进入时才构建，工坊、我的、图库的数据请求不必挤在启动期。
///
/// 开启「低内存模式」后改为只保留当前页面：离开的页签会被销毁，
/// 内存小的机器能立刻回收列表和图片，代价是切回来要重新构建一次
/// （发现页和详情有快照/磁盘缓存，恢复仍然很快）。
class AppWorkspace extends ConsumerStatefulWidget {
  const AppWorkspace({super.key, this.initialSection = SiteSection.discover});

  final SiteSection initialSection;

  @override
  ConsumerState<AppWorkspace> createState() => _AppWorkspaceState();
}

class _AppWorkspaceState extends ConsumerState<AppWorkspace> {
  late SiteSection _section = widget.initialSection;

  /// 已经构建过的页面；控制首次进入时才创建页面和数据请求。
  late final Set<SiteSection> _activated = <SiteSection>{widget.initialSection};

  void _navigate(SiteSection section) {
    if (_section == section) {
      return;
    }
    setState(() {
      _section = section;
      _activated.add(section);
    });
  }

  Widget _pageOf(SiteSection section) {
    return switch (section) {
      SiteSection.catalog => CatalogSearchPage(onNavigate: _navigate),
      SiteSection.gallery => GalleryPage(onNavigate: _navigate),
      SiteSection.studio => StudioPage(onNavigate: _navigate),
      SiteSection.mine => MinePage(onNavigate: _navigate),
      _ => DiscoverPage(onNavigate: _navigate),
    };
  }

  @override
  Widget build(BuildContext context) {
    final lowMemory = ref.watch(
      appSettingsProvider.select((settings) => settings.lowMemoryMode),
    );
    if (lowMemory) {
      // 只构建当前页：切换页签时旧页面直接从树里移除并释放。
      return ExcludeFocus(
        excluding: false,
        child: KeyedSubtree(
          key: ValueKey<String>('workspace-${_section.name}'),
          child: _pageOf(_section),
        ),
      );
    }
    const ordered = <SiteSection>[
      SiteSection.discover,
      SiteSection.catalog,
      SiteSection.gallery,
      SiteSection.studio,
      SiteSection.mine,
    ];
    final index = ordered.contains(_section)
        ? ordered.indexOf(_section)
        : 0;
    return IndexedStack(
      index: index,
      children: <Widget>[
        for (final section in ordered)
          ExcludeFocus(
            excluding: _section != section,
            child: _activated.contains(section)
                ? _pageOf(section)
                : const SizedBox.shrink(),
          ),
      ],
    );
  }
}
