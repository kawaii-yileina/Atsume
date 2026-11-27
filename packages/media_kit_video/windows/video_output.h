// This file is a part of media_kit
// (https://github.com/media-kit/media-kit).
//
// Copyright © 2021 & onwards, Hitesh Kumar Saini <saini123hitesh@gmail.com>.
// All rights reserved.
// Use of this source code is governed by MIT license that can be found in the
// LICENSE file.

#ifndef VIDEO_OUTPUT_H_
#define VIDEO_OUTPUT_H_

#include <optional>

#include <atomic>
#include <condition_variable>
#include <mutex>

#include <client.h>
#include <render.h>
#include <render_gl.h>

#include <future>
#include <memory>

#include <flutter/method_channel.h>
#include <flutter/plugin_registrar_windows.h>
#include <flutter/standard_method_codec.h>

#include "angle_surface_manager.h"
#include "thread_pool.h"

typedef struct _VideoOutputConfiguration {
  std::optional<int64_t> width;
  std::optional<int64_t> height;
  bool enable_hardware_acceleration;

  _VideoOutputConfiguration(std::optional<int64_t> width = std::nullopt,
                            std::optional<int64_t> height = std::nullopt,
                            bool enable_hardware_acceleration = true)
      : width(width),
        height(height),
        enable_hardware_acceleration(enable_hardware_acceleration) {}
} VideoOutputConfiguration;

class VideoOutput {
 public:
  int64_t texture_id() const { return texture_id_.load(); }
  int64_t width() const {
    // H/W
    if (surface_manager_ != nullptr && texture_id_.load()) {
      return surface_manager_->width();
    }
    // S/W
    if (pixel_buffer_ != nullptr && texture_id_.load()) {
      std::lock_guard<std::mutex> lock(textures_mutex_);
      auto it = pixel_buffer_textures_.find(texture_id_.load());
      if (it != pixel_buffer_textures_.end()) {
        return it->second->width;
      }
    }
    return width_.value_or(1);
  }
  int64_t height() const {
    // H/W
    if (surface_manager_ != nullptr && texture_id_.load()) {
      return surface_manager_->height();
    }
    // S/W
    if (pixel_buffer_ != nullptr && texture_id_.load()) {
      std::lock_guard<std::mutex> lock(textures_mutex_);
      auto it = pixel_buffer_textures_.find(texture_id_.load());
      if (it != pixel_buffer_textures_.end()) {
        return it->second->height;
      }
    }
    return height_.value_or(1);
  }

  VideoOutput(int64_t handle,
              VideoOutputConfiguration configuration,
              flutter::PluginRegistrarWindows* registrar,
              ThreadPool* thread_pool_ref);

  ~VideoOutput();

  void SetTextureUpdateCallback(
      std::function<void(int64_t, int64_t, int64_t)> callback);

  void SetSize(std::optional<int64_t> width, std::optional<int64_t> height);

 private:
  void Render();

  void CheckAndResize();

  void Resize(int64_t required_width, int64_t required_height);

  /// 真正重建纹理与底层 surface。只在没有已注册纹理时调用。
  void ResizeNow(int64_t required_width, int64_t required_height);

  int64_t GetVideoWidth();

  int64_t GetVideoHeight();

  /// 读取 mpv 的 `video-out-params`，返回显示尺寸与旋转角度。
  /// 属性不存在时返回 false，不修改输出参数。
  bool ReadVideoOutParams(int64_t& display_width,
                          int64_t& display_height,
                          int64_t& rotation);

  // 跨线程协作：mpv 回调线程、Flutter 纹理回调线程与析构线程可能同时
  // 接触 VideoOutput。lifetime_ 是所有异步操作的共享门闩，在 VideoOutput
  // 释放后仍由回调上下文持有，回调据此判断能否继续访问 this。
  struct Lifetime {
    std::mutex mutex;
    std::condition_variable cv;
    // 已受理但尚未结束的异步操作数量。
    int pending_operations = 0;
    // 析构开始后置 false，不再受理新操作。
    bool accepting = true;
    // 析构开始后置 true，已排队但未开始的操作直接跳过。
    bool disposed = false;
  };

  // 交给 mpv 更新回调的上下文。只持有 lifetime_ 与线程池指针，
  // 不依赖 VideoOutput 存活。
  struct RenderContext {
    RenderContext(std::shared_ptr<Lifetime> lifetime,
                  ThreadPool* thread_pool,
                  VideoOutput* owner)
        : lifetime(std::move(lifetime)),
          thread_pool(thread_pool),
          owner(owner) {}
    std::shared_ptr<Lifetime> lifetime;
    ThreadPool* thread_pool;
    // 仅在 lifetime->accepting 为 true 且操作已登记后使用。
    VideoOutput* owner;
  };

  static void OnRenderUpdate(void* context);

  /// 受理一个操作，返回是否成功。析构开始后返回 false。
  static bool TryStartOperation(const std::shared_ptr<Lifetime>& lifetime);

  /// 结束一个已受理的操作并唤醒等待中的析构线程。
  static void FinishOperation(const std::shared_ptr<Lifetime>& lifetime);

  /// 把操作投递到线程池并登记到 lifetime_。
  void PostOperation(std::function<void()> operation);

  /// 在线程池中执行“检查尺寸 + 渲染”，析构开始后跳过。
  void RunRenderCycle(const std::shared_ptr<Lifetime>& lifetime);

  /// 在线程池中重建纹理，析构开始后跳过。
  void RunResizeOperation(const std::shared_ptr<Lifetime>& lifetime,
                          int64_t required_width,
                          int64_t required_height);

  /// 为当前 render_context_ 安装更新回调。
  void AttachUpdateCallback();

  std::optional<int64_t> height_ = std::nullopt;
  std::optional<int64_t> width_ = std::nullopt;
  VideoOutputConfiguration configuration_ = VideoOutputConfiguration{};

  mpv_handle* handle_ = nullptr;
  mpv_render_context* render_context_ = nullptr;
  std::atomic<int64_t> texture_id_{0};
  flutter::PluginRegistrarWindows* registrar_ = nullptr;
  ThreadPool* thread_pool_ref_ = nullptr;
  // For preventing any asynchronous operations (primarily texture objects
  // deletion after unregister in |Resize|) access this object after
  // destruction.
  std::atomic<bool> destroyed_{false};

  std::shared_ptr<Lifetime> lifetime_ = std::make_shared<Lifetime>();

  // mpv 更新回调上下文，析构时在 |mpv_render_context_free| 之后释放。
  RenderContext* render_context_data_ = nullptr;

  // 纹理表会被 Flutter raster 线程与渲染线程同时访问，所有读写都要持锁；
  // width()/height() 是 const 方法，所以互斥量需要 mutable。
  mutable std::mutex textures_mutex_ = std::mutex();

  std::unordered_map<int64_t, std::unique_ptr<flutter::TextureVariant>>
      texture_variants_ = {};

  // H/W rendering.

  std::unique_ptr<ANGLESurfaceManager> surface_manager_ = nullptr;
  std::unordered_map<int64_t,
                     std::unique_ptr<FlutterDesktopGpuSurfaceDescriptor>>
      textures_ = {};

  // S/W rendering.

  std::unique_ptr<uint8_t[]> pixel_buffer_ = nullptr;
  std::unordered_map<int64_t, std::unique_ptr<FlutterDesktopPixelBuffer>>
      pixel_buffer_textures_ = {};

  // Public notifier. This is called when a new texture is registered & texture
  // ID is changed. Only happens when video output resolution changes.
  std::function<void(int64_t, int64_t, int64_t)> texture_update_callback_ =
      [](int64_t, int64_t, int64_t) {};
};

#endif  // VIDEO_OUTPUT_H_
