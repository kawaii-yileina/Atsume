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

## 补丁点三：析构时同步释放 mpv 渲染上下文

文件：`windows/video_output.cc`

原实现（`VideoOutput::~VideoOutput`）：

1. 在纹理注销回调里清空纹理，并立刻 `surface_manager_.reset(nullptr)`；
2. 析构末尾把 `mpv_render_context_free()` 丢到线程池，不等待结果。

问题：

- libmpv 的渲染 API 要求 OpenGL 渲染上下文必须在创建它的 EGL 上下文仍然
  current 的线程里释放；原实现投递到线程池时 `ANGLESurfaceManager::Draw`
  已经 `MakeCurrent(false)`，且 EGL 上下文已被销毁，属于未定义行为；
- `media_kit` 的 `Player.dispose()` 会在 5 秒后调用 `mpv_terminate_destroy()`，
  如果渲染上下文没有真正释放，libmpv 会直接 abort：
  `Broken API use: mpv_render_context_free() not called.`
  实测表现为 `0xc0000409`，崩溃线程栈落在 `libmpv-2.dll`。

补丁后：

1. 先注销纹理，等线程池把之前排队的 `Render`/`Resize` 任务跑完；
2. 再在线程池里 `MakeCurrent(true)` → `mpv_render_context_free()` →
   `MakeCurrent(false)`，并同步等待该任务结束；
3. 确认渲染上下文释放后才销毁 `ANGLESurfaceManager`；
4. 顺带修复 `texture_id_ == 0` 时仍等待注销回调导致的死锁。

## 补丁点四：纹理重建期间保持 mpv 渲染（首帧整片蓝色）

文件：`windows/video_output.cc`

原实现 `VideoOutput::Render()` 用 `if (texture_id_)` 包住整个渲染逻辑。
`Resize` 为了不出现“Flutter 还在读旧纹理、底层 surface 已经被改尺寸”的竞态，
会先把 `texture_id_` 置 0，等 Flutter 注销旧纹理后再注册新纹理。这段窗口期里
`Render()` 直接返回，所有帧都被丢弃。

mpv 的渲染 API 是拉取式的：更新回调只表示“有帧待渲染”，必须调用
`mpv_render_context_render()` 之后才会继续收到下一次回调。丢弃帧会让 mpv
停止推送更新，新纹理注册后不再有任何回调，画面就停在新纹理未初始化的内容上，
表现为整片蓝色；切全屏或切一次超分会重新触发渲染，才恢复成正常画面。

修补后：

1. `Render()` 只要渲染上下文存在就持续调用 `mpv_render_context_render()`，
   只有 `MarkTextureFrameAvailable` 依赖 `texture_id_`；软件渲染在没有纹理时
   拿不到缓冲区尺寸，仍跳过这一帧；
2. `SetSize` 更新目标尺寸后立即 `CheckAndResize()` 并渲染一帧，暂停播放或
   正好卡在注销窗口时也能换到新尺寸；
3. `ResizeNow` 先渲染当前帧，再通知 Flutter 新纹理尺寸，避免 Flutter 先显示
   一张还没画过的纹理；
4. 纹理 map 的写锁收窄到只保护插入，渲染和纹理更新回调不再持锁。

## 维护约定

- 升级 `media_kit_video` 时，先对比新版本 `windows/video_output.cc` 是否已修复
  上述顺序问题；已修复就删除本地副本和 `dependency_overrides`。
- 同时检查新版 Dart 侧是否仍会在 `videoParams` 变化时无条件覆盖输出尺寸；
  已修复就可以去掉补丁点二。
- 不要在本目录里顺手改 Dart 侧 API 或样式；补丁范围只限纹理重建顺序、输出尺寸和渲染上下文释放。
- 本副本跟随 `media_kit_video 2.0.1`，补丁日期 2026-11-20、2026-11-22、2026-11-26。
