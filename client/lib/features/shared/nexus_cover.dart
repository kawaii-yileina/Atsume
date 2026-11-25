import 'package:material_ui/material_ui.dart';

import '../../core/image/nexus_image.dart';
import '../../design/tokens.dart';

/// 带占位与失败兜底的封面图。
///
/// 搜索结果、发现番剧、发现影视三处原先各写了一份“空地址给占位、
/// 加载失败给兜底”的逻辑；这里把地址判断统一，占位内容仍由页面决定，
/// 保证三处的视觉保持原样。
class NexusCover extends StatelessWidget {
  const NexusCover({
    super.key,
    required this.url,
    required this.placeholder,
    this.errorWidget,
    this.emptyWidget,
  });

  final String url;

  /// 图片加载过程中显示的占位内容。
  final Widget placeholder;

  /// 图片加载失败时显示的内容；为空时回退到 [placeholder]。
  final Widget? errorWidget;

  /// 地址为空时显示的内容；为空时回退到 [placeholder]。
  final Widget? emptyWidget;

  @override
  Widget build(BuildContext context) {
    if (url.isEmpty) {
      return emptyWidget ?? placeholder;
    }
    return NexusImage(
      url,
      placeholder: placeholder,
      errorWidget: errorWidget ?? placeholder,
    );
  }
}

/// 封面不可用时的统一兜底：面板底色加一个禁用图片图标。
///
/// 发现页的番剧卡片和影视卡片原先各有一份逐字相同的实现。
class NexusCoverUnavailable extends StatelessWidget {
  const NexusCoverUnavailable({super.key});

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    return ColoredBox(
      color: colors.panel,
      child: Center(
        child: Icon(
          Icons.image_not_supported_outlined,
          size: 20,
          color: colors.muted,
        ),
      ),
    );
  }
}
