import 'package:media_kit/media_kit.dart';

/// 初始化 libmpv 运行时。
///
/// 只使用 exe 目录下那一份 `libmpv-2.dll`：`media_kit_video_plugin.dll` 在进程
/// 启动时就静态导入了它，再从别的路径加载同名 dll 会出现两份实例并崩溃。
/// 因此升级 libmpv 只能替换 `vendor/mpv/windows-x64/libmpv-2.dll` 后重新构建，
/// 页面和播放层都不需要知道版本细节。
void initializePlayerRuntime() {
  MediaKit.ensureInitialized();
}
