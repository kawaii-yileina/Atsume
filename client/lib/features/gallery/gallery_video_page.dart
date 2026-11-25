import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:path/path.dart' as p;
import 'package:webview_windows/webview_windows.dart';

import '../../core/backend/backend_controller.dart';
import '../../design/tokens.dart';
import '../shared/brand_header.dart';
import 'model/gallery_models.dart';

/// 图集内嵌视频播放页。
///
/// 源站给的是 iframe 播放器而不是统一格式的直链，所以这里用 WebView2
/// 直接加载播放器，既保留源站控件，也能覆盖大多数第三方播放源。
class GalleryVideoPage extends ConsumerStatefulWidget {
  const GalleryVideoPage({
    super.key,
    required this.media,
    required this.title,
    this.sourceName = '',
  });

  final GalleryMedia media;
  final String title;
  final String sourceName;

  @override
  ConsumerState<GalleryVideoPage> createState() => _GalleryVideoPageState();
}

class _GalleryVideoPageState extends ConsumerState<GalleryVideoPage> {
  static bool _environmentReady = false;

  WebviewController? _controller;
  final List<StreamSubscription<dynamic>> _subscriptions =
      <StreamSubscription<dynamic>>[];
  bool _controllerReady = false;
  bool _initialized = false;
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    unawaited(_initialize());
  }

  Future<void> _initialize() async {
    try {
      final version = await WebviewController.getWebViewVersion();
      if (version == null || version.isEmpty) {
        if (mounted) {
          setState(() {
            _loading = false;
            _error =
                '本机没有安装 WebView2 Runtime，无法在应用内播放这个视频。'
                '可以安装后重试，或复制视频地址到浏览器打开。';
          });
        }
        return;
      }
      if (!_environmentReady) {
        // WebView2 默认把缓存写到用户目录；这里固定到应用数据目录，
        // 与浏览器 profile、日志一起跟随 exe 所在磁盘。
        final dataDir = ref.read(backendServiceProvider).paths.dataDir;
        await WebviewController.initializeEnvironment(
          userDataPath: p.join(dataDir, 'webview2'),
        );
        _environmentReady = true;
      }
      final controller = WebviewController();
      _controller = controller;
      await controller.initialize();
      _controllerReady = true;
      _subscriptions.add(
        controller.loadingState.listen((state) {
          if (!mounted) {
            return;
          }
          setState(() => _loading = state == LoadingState.loading);
        }),
      );
      _subscriptions.add(
        controller.onLoadError.listen((status) {
          if (!mounted) {
            return;
          }
          setState(() {
            _loading = false;
            _error = '视频页加载失败：$status';
          });
        }),
      );
      await controller.setBackgroundColor(Colors.black);
      await controller.setPopupWindowPolicy(WebviewPopupWindowPolicy.deny);
      await controller.loadUrl(widget.media.url);
      if (mounted) {
        setState(() => _initialized = true);
      }
    } on PlatformException catch (error) {
      if (mounted) {
        setState(() {
          _loading = false;
          _error = '无法启动 WebView2：${error.message ?? error.code}';
        });
      }
    } catch (error) {
      // 插件内部错误不一定是 PlatformException；不能让页面停在加载态。
      if (mounted) {
        setState(() {
          _loading = false;
          _error = '视频页初始化失败：$error';
        });
      }
    }
  }

  Future<void> _copyUrl() async {
    await Clipboard.setData(ClipboardData(text: widget.media.url));
    if (!mounted) {
      return;
    }
    ScaffoldMessenger.of(context)
        .showSnackBar(const SnackBar(content: Text('视频地址已复制'), width: 260));
  }

  Future<void> _reload() async {
    if (!_initialized) {
      return;
    }
    setState(() {
      _error = null;
      _loading = true;
    });
    await _controller?.reload();
  }

  /// 初始化失败（含未安装 Runtime）后重新尝试，而不是让用户退出重进。
  Future<void> _retry() async {
    if (_initialized) {
      await _reload();
      return;
    }
    setState(() {
      _error = null;
      _loading = true;
    });
    await _initialize();
  }

  @override
  void dispose() {
    for (final subscription in _subscriptions) {
      unawaited(subscription.cancel());
    }
    // 只有 initialize() 成功返回的 controller 才能安全 dispose；
    // 未安装 Runtime 或初始化中途失败时，插件的 dispose 会因延迟初始化而抛错。
    if (_controllerReady) {
      unawaited(_controller?.dispose());
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Scaffold(
      backgroundColor: colors.ground,
      body: Column(
        children: <Widget>[
          _VideoTopBar(
            title: widget.title,
            sourceName: widget.sourceName,
            onBack: () => Navigator.of(context).pop(),
            onCopy: _copyUrl,
            onReload: _initialized ? _reload : _retry,
          ),
          Expanded(
            child: Padding(
              padding: const EdgeInsets.fromLTRB(32, 24, 32, 32),
              child: Column(
                children: <Widget>[
                  Expanded(
                    child: ClipRRect(
                      borderRadius: NexusRadii.lg,
                      child: Container(
                        color: Colors.black,
                        child: Stack(
                          fit: StackFit.expand,
                          children: <Widget>[
                            if (_initialized)
                              Webview(
                                _controller!,
                                // 视频播放本身不需要摄像头、麦克风、定位等权限；
                                // 除插件无法识别的未知类型外一律拒绝。
                                permissionRequested: (url, kind, initiated) =>
                                    Future<WebviewPermissionDecision>.value(
                                      kind == WebviewPermissionKind.unknown
                                          ? WebviewPermissionDecision.allow
                                          : WebviewPermissionDecision.deny,
                                    ),
                              ),
                            if (_loading && _error == null)
                              const Center(
                                child: SizedBox(
                                  width: 26,
                                  height: 26,
                                  child: CircularProgressIndicator(
                                    strokeWidth: 1.6,
                                    color: Colors.white70,
                                  ),
                                ),
                              ),
                            if (_error != null)
                              _VideoError(
                                message: _error!,
                                onCopy: _copyUrl,
                                onRetry: _retry,
                              ),
                          ],
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(height: 16),
                  Row(
                    children: <Widget>[
                      Expanded(
                        child: Text(
                          widget.title,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: textTheme.titleMedium,
                        ),
                      ),
                      const SizedBox(width: 16),
                      Text(
                        '来源：${widget.sourceName.isEmpty ? '未知' : widget.sourceName}',
                        style: textTheme.labelSmall,
                      ),
                    ],
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _VideoTopBar extends StatelessWidget {
  const _VideoTopBar({
    required this.title,
    required this.sourceName,
    required this.onBack,
    required this.onCopy,
    this.onReload,
  });

  final String title;
  final String sourceName;
  final VoidCallback onBack;
  final VoidCallback onCopy;
  final VoidCallback? onReload;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      height: 66,
      padding: const EdgeInsets.symmetric(horizontal: 32),
      decoration: BoxDecoration(
        color: colors.panel,
        border: Border(bottom: BorderSide(color: colors.strong)),
      ),
      child: Row(
        children: <Widget>[
          IconButton(
            onPressed: onBack,
            tooltip: '返回图集',
            icon: Icon(Icons.arrow_back, size: 20, color: colors.ink),
            style: IconButton.styleFrom(
              shape: const RoundedRectangleBorder(borderRadius: NexusRadii.md),
            ),
          ),
          const SizedBox(width: 10),
          Text('视频', style: textTheme.labelLarge?.copyWith(fontSize: 12.5)),
          const SizedBox(width: 10),
          Text('/', style: textTheme.labelSmall),
          const SizedBox(width: 10),
          Expanded(
            child: Text(
              title.isEmpty ? '图集视频' : title,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: textTheme.bodyMedium?.copyWith(fontSize: 13),
            ),
          ),
          if (sourceName.isNotEmpty)
            Text(
              sourceName,
              style: textTheme.labelSmall?.copyWith(
                fontSize: 9.5,
                color: colors.muted,
              ),
            ),
          const SizedBox(width: 12),
          IconButton(
            onPressed: onReload,
            tooltip: '重新加载',
            icon: Icon(Icons.refresh, size: 19, color: colors.muted),
            style: IconButton.styleFrom(
              shape: const RoundedRectangleBorder(borderRadius: NexusRadii.md),
            ),
          ),
          IconButton(
            onPressed: onCopy,
            tooltip: '复制视频地址',
            icon: Icon(Icons.link, size: 19, color: colors.muted),
            style: IconButton.styleFrom(
              shape: const RoundedRectangleBorder(borderRadius: NexusRadii.md),
            ),
          ),
          const SizedBox(width: 10),
          const SizedBox(width: 180, child: BrandHeader(compact: true)),
        ],
      ),
    );
  }
}

class _VideoError extends StatelessWidget {
  const _VideoError({
    required this.message,
    required this.onCopy,
    this.onRetry,
  });

  final String message;
  final VoidCallback onCopy;
  final VoidCallback? onRetry;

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
                    OutlinedButton(onPressed: onRetry, child: const Text('重试')),
                  OutlinedButton(
                    onPressed: onCopy,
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
