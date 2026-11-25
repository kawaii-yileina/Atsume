import 'package:window_manager/window_manager.dart';

/// 剧场需要的窗口能力。
///
/// 把 window_manager 隔在这一个实现里，页面和测试只依赖接口。
abstract interface class TheaterWindow {
  bool get isFullscreen;

  Future<void> setFullscreen(bool value);
}

/// 正式实现，直接操作当前窗口。
class NativeTheaterWindow implements TheaterWindow {
  @override
  bool get isFullscreen =>
      WindowManager.instance.getCurrent()?.isFullScreen ?? false;

  @override
  Future<void> setFullscreen(bool value) async {
    final window = WindowManager.instance.getCurrent();
    if (window == null) {
      return;
    }
    window.isFullScreen = value;
  }
}
