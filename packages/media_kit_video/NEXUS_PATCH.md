# 本地修补说明：media_kit_video

这是 `media_kit_video 2.0.1` 的本地副本，只用于修 Windows 上切换片源分辨率时
的崩溃问题。除下面列出的文件外，其余内容与 pub.dev 发布的 2.0.1 一致。

## 补丁点

文件：`windows/video_output.cc`、`windows/video_output.h`

原实现（`VideoOutput::Resize`）：

1. 异步调用 `UnregisterTexture` 注销旧纹理；
2. 不等待注销回调，立刻 `surface_manager_->SetSize(...)` 改写底层 surface；
3. 马上注册新纹理。

Flutter 侧可能仍在读取旧的 DXGI 共享纹理，于是出现
`flutter_windows.dll` 访问冲突（`0xc0000005`，偏移 `0xf9a4c9`）。
相同操作在 media_kit 自带的 libmpv 0.36 上也能复现，不是 libmpv 版本问题。

修补后：

1. `Resize` 只负责注销旧纹理，并记录一次待处理的 resize；
2. 在注销回调里删掉纹理资源，再把重建任务投递到线程池；
3. `ResizeNow` 在确认没有已注册纹理后才执行 `SetSize` 和注册；
4. `CheckAndResize` 在 `texture_id_ == 0` 时直接返回，避免重复重建；
5. 析构时等待待处理的 resize 回调结束，避免访问已释放对象。

## 补丁点二：显式输出尺寸不被视频分辨率覆盖

文件：`lib/src/video_controller/native_video_controller/real.dart`

原实现对 `player.stream.videoParams` 做监听，每次视频分辨率变化都调用
`VideoOutputManager.SetSize`，把输出纹理改回源分辨率。结果是 Flutter 侧刚把
mpv 输出调到窗口/全屏尺寸，文件一加载又退回 640×360，最后由 Flutter 的
Texture 双线性放大，全屏就会发糊，Anime4K 和 `ewa_lanczossharp` 也没有在
显示尺寸上执行。

补丁后：只要上层通过 `VideoController.setSize` 显式指定过宽高，视频参数变化
就直接跳过，不再覆盖输出尺寸；调用 `setSize()` 清空宽高后恢复原自动行为。

## 维护约定

- 升级 `media_kit_video` 时，先对比新版本 `windows/video_output.cc` 是否已修复
  上述顺序问题；已修复就删除本地副本和 `dependency_overrides`。
- 同时检查新版 Dart 侧是否仍会在 `videoParams` 变化时无条件覆盖输出尺寸；
  已修复就可以去掉补丁点二。
- 不要在本目录里顺手改 Dart 侧 API 或样式；补丁范围只限纹理重建顺序和输出尺寸。
- 本副本跟随 `media_kit_video 2.0.1`，补丁日期 2026-11-20、2026-11-22。
