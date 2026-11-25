import 'dart:async';

import 'package:flutter/widgets.dart';

/// 剧场右侧面板。
enum TheaterPanel { episodes, settings }

/// 剧场控件的显示/隐藏状态。
///
/// 播放中 2.4 秒无操作后控件和光标一起隐藏；暂停、打开面板时保持可见。
/// 只管“什么时候显示”，不参与播放逻辑。
class TheaterChromeController extends ChangeNotifier {
  TheaterChromeController({
    this.hideDelay = const Duration(milliseconds: 2400),
  });

  final Duration hideDelay;

  bool _visible = true;
  bool _playing = true;
  bool _error = false;
  bool _loading = false;
  TheaterPanel? _panel;
  bool _menuOpen = false;
  bool _disposed = false;

  bool get visible => _visible;
  bool get cursorHidden => !_visible && _panel == null;
  TheaterPanel? get panel => _panel;
  bool get panelOpen => _panel != null;

  /// 播放状态变化时调用；位置更新不会重复触发。
  void setPlaying(bool playing) {
    if (_playing == playing) {
      return;
    }
    _playing = playing;
    if (!playing) {
      _show();
    }
    _scheduleHide();
  }

  /// 鼠标移动、按键、点击画面时唤醒。
  void wake() {
    _show();
    _scheduleHide();
  }

  /// 播放出错时控件保持可见，避免用户面对全黑画面无从操作。
  void setError(bool value) {
    if (_error == value) {
      return;
    }
    _error = value;
    if (value) {
      _show();
    }
    _scheduleHide();
  }

  /// 加载或缓冲期间控件保持可见，否则黑屏时用户找不到任何入口。
  void setLoading(bool value) {
    if (_loading == value) {
      return;
    }
    _loading = value;
    if (value) {
      _show();
    }
    _scheduleHide();
  }

  void openPanel(TheaterPanel panel) {
    _panel = panel;
    _visible = true;
    _scheduleHide();
    _notify();
  }

  void closePanel() {
    if (_panel == null) {
      return;
    }
    _panel = null;
    _notify();
    _scheduleHide();
  }

  void togglePanel(TheaterPanel panel) {
    if (_panel == panel) {
      closePanel();
    } else {
      openPanel(panel);
    }
  }

  /// 弹出菜单由 Overlay 承载，鼠标悬停不会传到下面的画面，自动隐藏计时
  /// 必须暂停；否则用户还在看菜单，底栏已经淡出，选完选项后像控件消失。
  void setMenuOpen(bool open) {
    if (_menuOpen == open || _disposed) {
      return;
    }
    _menuOpen = open;
    _show();
    if (open) {
      _timer?.cancel();
    } else {
      // 菜单关闭后重新给用户完整的操作时间，不要求再动一次鼠标。
      _scheduleHide();
    }
    _notify();
  }

  void _show() {
    if (!_visible) {
      _visible = true;
      _notify();
    }
  }

  void _scheduleHide() {
    _timer?.cancel();
    if (_disposed ||
        !_playing ||
        _panel != null ||
        _menuOpen ||
        _error ||
        _loading) {
      return;
    }
    _timer = Timer(hideDelay, () {
      _visible = false;
      _notify();
    });
  }

  Timer? _timer;

  void _notify() {
    if (!_disposed) {
      notifyListeners();
    }
  }

  @override
  void dispose() {
    _disposed = true;
    _timer?.cancel();
    super.dispose();
  }
}

/// 把剧场控件状态向下传给弹出菜单。
///
/// 菜单本体在 Overlay 里，拿不到剧场页的 controller；触发器仍在页面内，
/// 所以由菜单在打开/关闭时通过这个作用域通知控件控制器暂停自动隐藏。
class TheaterChromeScope extends InheritedWidget {
  const TheaterChromeScope({
    super.key,
    required this.controller,
    required super.child,
  });

  final TheaterChromeController controller;

  static TheaterChromeController? maybeOf(BuildContext context) {
    return context
        .dependOnInheritedWidgetOfExactType<TheaterChromeScope>()
        ?.controller;
  }

  @override
  bool updateShouldNotify(TheaterChromeScope oldWidget) {
    return controller != oldWidget.controller;
  }
}
