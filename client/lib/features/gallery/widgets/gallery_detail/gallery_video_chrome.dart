import 'package:material_ui/material_ui.dart';

import '../../../../design/tokens.dart';
import '../../../shared/brand_header.dart';

/// 视频播放页顶栏：返回、标题、来源、重载和复制地址。
///
/// 文件播放与内嵌播放页共用，避免两套页面的顶栏行为和文案慢慢分叉。
class GalleryVideoTopBar extends StatelessWidget {
  const GalleryVideoTopBar({
    super.key,
    required this.title,
    required this.sourceName,
    required this.onBack,
    required this.onCopy,
    this.onReload,
    this.overlay = false,
  });

  final String title;
  final String sourceName;
  final VoidCallback onBack;
  final VoidCallback onCopy;
  final VoidCallback? onReload;

  /// 叠在视频画面上时使用深色渐变和白字，不占画面外的布局。
  final bool overlay;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final foreground = overlay ? Colors.white : colors.ink;
    final secondary = overlay ? Colors.white70 : colors.muted;

    return Container(
      height: overlay ? 76 : 66,
      padding: EdgeInsets.symmetric(horizontal: overlay ? 24 : 32),
      decoration: overlay
          ? const BoxDecoration(
              gradient: LinearGradient(
                begin: Alignment.topCenter,
                end: Alignment.bottomCenter,
                colors: <Color>[Color(0xE608090B), Color(0x0008090B)],
              ),
            )
          : BoxDecoration(
              color: colors.panel,
              border: Border(bottom: BorderSide(color: colors.strong)),
            ),
      child: Row(
        children: <Widget>[
          IconButton(
            onPressed: onBack,
            tooltip: '返回图集',
            icon: Icon(Icons.arrow_back, size: 20, color: foreground),
            style: IconButton.styleFrom(
              shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
            ),
          ),
          const SizedBox(width: 10),
          Text(
            '视频',
            style: textTheme.labelLarge?.copyWith(
              fontSize: 12.5,
              color: overlay ? Colors.white70 : null,
            ),
          ),
          const SizedBox(width: 10),
          Text(
            '/',
            style: textTheme.labelSmall?.copyWith(
              color: overlay ? Colors.white38 : null,
            ),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Text(
              title.isEmpty ? '图集视频' : title,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: textTheme.bodyMedium?.copyWith(
                fontSize: 13,
                color: overlay ? Colors.white : null,
              ),
            ),
          ),
          if (sourceName.isNotEmpty)
            Text(
              sourceName,
              style: textTheme.labelSmall?.copyWith(
                fontSize: 9.5,
                color: secondary,
              ),
            ),
          const SizedBox(width: 12),
          IconButton(
            onPressed: onReload,
            tooltip: '重新加载',
            icon: Icon(Icons.refresh, size: 19, color: secondary),
            style: IconButton.styleFrom(
              shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
            ),
          ),
          IconButton(
            onPressed: onCopy,
            tooltip: '复制视频地址',
            icon: Icon(Icons.link, size: 19, color: secondary),
            style: IconButton.styleFrom(
              shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
            ),
          ),
          if (!overlay) ...<Widget>[
            const SizedBox(width: 10),
            const SizedBox(width: 180, child: BrandHeader(compact: true)),
          ],
        ],
      ),
    );
  }
}

/// 视频播放失败的说明与可执行操作。
class GalleryVideoError extends StatelessWidget {
  const GalleryVideoError({
    super.key,
    required this.message,
    required this.onCopy,
    this.onRetry,
  });

  final String message;
  final VoidCallback onCopy;
  final VoidCallback? onRetry;

  /// 错误面板固定在黑色画面上，按钮必须用浅色描边，不能跟随页面主题。
  static final ButtonStyle _buttonStyle = OutlinedButton.styleFrom(
    foregroundColor: Colors.white70,
    side: const BorderSide(color: Colors.white24),
    shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
  );

  @override
  Widget build(BuildContext context) {
    final textTheme = Theme.of(context).textTheme;

    return Center(
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 520),
        child: Padding(
          padding: const EdgeInsets.all(28),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              Text(
                message,
                textAlign: TextAlign.center,
                style: textTheme.bodyMedium?.copyWith(color: Colors.white70),
              ),
              const SizedBox(height: 16),
              Wrap(
                spacing: 8,
                children: <Widget>[
                  if (onRetry != null)
                    OutlinedButton(
                      onPressed: onRetry,
                      style: _buttonStyle,
                      child: const Text('重试'),
                    ),
                  OutlinedButton(
                    onPressed: onCopy,
                    style: _buttonStyle,
                    child: const Text('复制视频地址'),
                  ),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }
}
