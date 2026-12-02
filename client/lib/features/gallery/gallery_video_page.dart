import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:path/path.dart' as p;
import 'package:webview_windows/webview_windows.dart';

import '../../core/backend/backend_controller.dart';
import '../../core/logging/app_logger.dart';
import '../../design/tokens.dart';
import 'model/gallery_models.dart';
import 'widgets/gallery_detail/gallery_video_chrome.dart';

/// 图集内嵌视频播放页。
///
/// 源站给的是播放器页面而不是统一格式的直链，所以这里用 WebView2
/// 直接加载播放器，既保留源站控件，也能覆盖大多数第三方播放源。
/// 直链媒体由 [GalleryFileVideoPage] 交给 libmpv 播放，不走这里。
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
    AppLogger.instance.info('打开内嵌视频页：${widget.media.url}');
    try {
      final version = await WebviewController.getWebViewVersion();
      if (version == null || version.isEmpty) {
        AppLogger.instance.warn('内嵌视频页无法启动：本机没有 WebView2 Runtime');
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
          if (state == LoadingState.none) {
            AppLogger.instance.info('内嵌视频页加载完成：${widget.media.url}');
          }
        }),
      );
      _subscriptions.add(
        controller.onLoadError.listen((status) {
          final message = _describeError(status);
          AppLogger.instance.error('内嵌视频页加载失败：$status，地址：${widget.media.url}');
          if (!mounted) {
            return;
          }
          setState(() {
            _loading = false;
            _error = '视频页加载失败：$message';
          });
        }),
      );
      await controller.setBackgroundColor(Colors.black);
      await controller.setPopupWindowPolicy(WebviewPopupWindowPolicy.deny);
      await controller.loadUrl(widget.media.url);
      if (mounted) {
        setState(() => _initialized = true);
      }
    } on PlatformException catch (error, stackTrace) {
      AppLogger.instance.error(
        '内嵌视频页启动失败（PlatformException）：${widget.media.url}',
        error: error,
        stackTrace: stackTrace,
      );
      if (mounted) {
        setState(() {
          _loading = false;
          _error = '无法启动 WebView2：${error.message ?? error.code}';
        });
      }
    } catch (error, stackTrace) {
      // 插件内部错误不一定是 PlatformException；不能让页面停在加载态。
      AppLogger.instance.error(
        '内嵌视频页初始化失败：${widget.media.url}',
        error: error,
        stackTrace: stackTrace,
      );
      if (mounted) {
        setState(() {
          _loading = false;
          _error = '视频页初始化失败：$error';
        });
      }
    }
  }

  /// 把 WebView2 的错误枚举翻译成用户能理解的原因。
  String _describeError(WebErrorStatus status) {
    return switch (status) {
      WebErrorStatus.WebErrorStatusHostNameNotResolved => '找不到播放器域名，请检查网络',
      WebErrorStatus.WebErrorStatusCannotConnect => '无法连接播放器服务器',
      WebErrorStatus.WebErrorStatusServerUnreachable => '播放器服务器不可达',
      WebErrorStatus.WebErrorStatusTimeout => '播放器页面加载超时',
      WebErrorStatus.WebErrorStatusConnectionAborted => '播放器页面连接被中断',
      WebErrorStatus.WebErrorStatusConnectionReset => '播放器页面连接被重置',
      WebErrorStatus.WebErrorStatusDisconnected => '网络已断开',
      WebErrorStatus.WebErrorStatusOperationCanceled => '加载被取消',
      WebErrorStatus.WebErrorStatusRedirectFailed => '播放器页面重定向失败',
      WebErrorStatus.WebErrorStatusCertificateExpired => '播放器证书已过期',
      WebErrorStatus.WebErrorStatusCertificateIsInvalid => '播放器证书无效',
      WebErrorStatus.WebErrorStatusCertificateCommonNameIsIncorrect =>
        '播放器证书与域名不匹配',
      WebErrorStatus.WebErrorStatusValidAuthenticationCredentialsRequired =>
        '播放器需要登录后才能访问',
      WebErrorStatus.WebErrorStatusValidProxyAuthenticationRequired => '代理需要认证',
      WebErrorStatus.WebErrorStatusErrorHTTPInvalidServerResponse =>
        '播放器返回了无效响应',
      WebErrorStatus.WebErrorStatusUnexpectedError => '播放器页面发生未知错误',
      _ => '$status',
    };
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
    AppLogger.instance.info('重新加载内嵌视频页：${widget.media.url}');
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
    AppLogger.instance.info('重试打开内嵌视频页：${widget.media.url}');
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
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Scaffold(
      backgroundColor: colors.ground,
      body: Column(
        children: <Widget>[
          GalleryVideoTopBar(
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
                      borderRadius: AtsumeRadii.lg,
                      child: Container(
                        color: Colors.black,
                        child: Stack(
                          fit: StackFit.expand,
                          children: <Widget>[
                            if (_initialized)
                              Webview(
                                _controller!,
                                // 视频播放本身不需要摄像头、麦克风、定位等权限。
                                // 一律拒绝：插件把无法识别的类型标成 unknown，
                                // 放行 unknown 等于对未知能力默认放行（fail-open）。
                                permissionRequested: (url, kind, initiated) =>
                                    Future<WebviewPermissionDecision>.value(
                                      WebviewPermissionDecision.deny,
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
                              GalleryVideoError(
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
