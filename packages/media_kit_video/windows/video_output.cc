// This file is a part of media_kit
// (https://github.com/media-kit/media-kit).
//
// Copyright © 2021 & onwards, Hitesh Kumar Saini <saini123hitesh@gmail.com>.
// All rights reserved.
// Use of this source code is governed by MIT license that can be found in the
// LICENSE file.

#include "video_output.h"

#include <algorithm>
#include <cmath>

// Limit the frame size to 1080p in software rendering.
// This is for performance reasons & to avoid allocating too much memory.
#define SW_RENDERING_MAX_WIDTH 1920
#define SW_RENDERING_MAX_HEIGHT 1080
#define SW_RENDERING_PIXEL_BUFFER_SIZE \
  (SW_RENDERING_MAX_WIDTH) * (SW_RENDERING_MAX_HEIGHT) * (4)

VideoOutput::VideoOutput(int64_t handle,
                         VideoOutputConfiguration configuration,
                         flutter::PluginRegistrarWindows* registrar,
                         ThreadPool* thread_pool_ref)
    : handle_(reinterpret_cast<mpv_handle*>(handle)),
      width_(configuration.width),
      height_(configuration.height),
      configuration_(configuration),
      registrar_(registrar),
      thread_pool_ref_(thread_pool_ref) {
  // The constructor must be invoked through the thread pool, because
  // |ANGLESurfaceManager| & libmpv render context creation can conflict with
  // the existing |Render| or |Resize| calls from another |VideoOutput|
  // instances (which will result in access violation).
  auto future = thread_pool_ref_->Post([&]() {
    mpv_set_option_string(handle_, "video-sync", "audio");
    mpv_set_option_string(handle_, "video-timing-offset", "0");
    // First try to initialize video playback with hardware acceleration &
    // |ANGLESurfaceManager|, use S/W API as fallback.
    auto is_hardware_acceleration_enabled = false;
    // Attempt to use H/W rendering.
    if (configuration.enable_hardware_acceleration) {
      try {
        // OpenGL context needs to be set before |mpv_render_context_create|.
        surface_manager_ = std::make_unique<ANGLESurfaceManager>(
            static_cast<int32_t>(width_.value_or(1)),
            static_cast<int32_t>(height_.value_or(1)));
        surface_manager_->MakeCurrent(true);
        Resize(width_.value_or(1), height_.value_or(1));
        mpv_opengl_init_params gl_init_params{
            [](auto, auto name) {
              return reinterpret_cast<void*>(eglGetProcAddress(name));
            },
            nullptr,
        };
        mpv_render_param params[] = {
            {MPV_RENDER_PARAM_API_TYPE, MPV_RENDER_API_TYPE_OPENGL},
            {MPV_RENDER_PARAM_OPENGL_INIT_PARAMS, &gl_init_params},
            {MPV_RENDER_PARAM_INVALID, nullptr},
        };
        // Create render context.
        if (mpv_render_context_create(&render_context_, handle_, params) == 0) {
          AttachUpdateCallback();
          // Set flag to true, indicating that H/W rendering is supported.
          is_hardware_acceleration_enabled = true;
          std::cout << "media_kit: VideoOutput: Using H/W rendering."
                    << std::endl;
        }
      } catch (...) {
        // Do nothing.
        // Likely received an |std::runtime_error| from |ANGLESurfaceManager|,
        // which indicates that H/W rendering is not supported.
      }
    }
    if (!is_hardware_acceleration_enabled) {
      std::cout << "media_kit: VideoOutput: Using S/W rendering." << std::endl;
      // Allocate a "large enough" buffer ahead of time.
      pixel_buffer_ =
          std::make_unique<uint8_t[]>(SW_RENDERING_PIXEL_BUFFER_SIZE);
      Resize(width_.value_or(1), height_.value_or(1));
      mpv_render_param params[] = {
          {MPV_RENDER_PARAM_API_TYPE, MPV_RENDER_API_TYPE_SW},
          {MPV_RENDER_PARAM_INVALID, nullptr},
      };
      if (mpv_render_context_create(&render_context_, handle_, params) == 0) {
        AttachUpdateCallback();
      }
    }
  });
  future.wait();
}

VideoOutput::~VideoOutput() {
  // 先关闭门闩：此后不再受理新的渲染/resize 操作，已排队但未开始的操作
  // 在执行时会跳过（它们只持有 lifetime_ 与 this 指针，不解引用 this）。
  auto lifetime = lifetime_;
  {
    std::lock_guard<std::mutex> lock(lifetime->mutex);
    lifetime->accepting = false;
    lifetime->disposed = true;
  }
  destroyed_.store(true);

  // 第一步：在线程池上停掉 mpv 更新回调。
  // 单线程池保证此前排队的 Render 都先执行完；停掉回调后不会再有新的
  // 渲染任务。不能在析构线程直接调用，避免与正在执行的渲染竞争。
  if (render_context_ != nullptr) {
    auto detach_promise = std::promise<void>();
    thread_pool_ref_->Post([&]() {
      mpv_render_context_set_update_callback(render_context_, nullptr, nullptr);
      detach_promise.set_value();
    });
    detach_promise.get_future().wait();
  }

  // 第二步：等待所有已受理的异步操作结束。
  // 操作在真正执行前会检查 |disposed|，所以这里只等计数归零，
  // 不必区分渲染任务与 resize 回调。
  {
    std::unique_lock<std::mutex> lock(lifetime->mutex);
    lifetime->cv.wait(lock, [&]() { return lifetime->pending_operations == 0; });
  }

  // 第三步：注销纹理，并等线程池把清理任务执行完。
  // 只有纹理注销回调被调用、且队列里的旧任务执行过之后，才能安全地销毁
  // ANGLE 上下文和 mpv 渲染上下文。
  if (texture_id_.load() != 0) {
    auto texture_id = texture_id_.exchange(0);
    auto promise = std::promise<void>();
    registrar_->texture_registrar()->UnregisterTexture(
        texture_id, [&, texture_id]() {
          thread_pool_ref_->Post([&, id = texture_id]() {
            std::cout << "media_kit: VideoOutput: Free Texture: " << id
                      << std::endl;
            std::cout << "VideoOutput::~VideoOutput: "
                      << reinterpret_cast<int64_t>(handle_) << std::endl;
            {
              std::lock_guard<std::mutex> lock(textures_mutex_);
              texture_variants_.clear();
              // H/W
              textures_.clear();
              // S/W
              pixel_buffer_textures_.clear();
            }
            promise.set_value();
          });
        });
    promise.get_future().wait();
  }

  // 第四步：释放 mpv 渲染上下文，并同步等待完成。
  //
  // libmpv 要求 OpenGL 渲染上下文必须在创建它的 EGL 上下文仍为 current 时释放，
  // 并且必须早于 mpv_terminate_destroy。原实现把 free 投递到线程池后立刻返回，
  // 同时先销毁了 |ANGLESurfaceManager|；结果 free 在没有 current 上下文的情况下
  // 执行，libmpv 之后 terminate 时检测到渲染上下文仍然存在，直接 abort
  // （0xc0000409，日志为 “mpv_render_context_free() not called”）。
  auto release_promise = std::promise<void>();
  thread_pool_ref_->Post([&]() {
    if (surface_manager_ != nullptr) {
      surface_manager_->MakeCurrent(true);
    }
    if (render_context_ != nullptr) {
      mpv_render_context_free(render_context_);
      render_context_ = nullptr;
    }
    if (surface_manager_ != nullptr) {
      surface_manager_->MakeCurrent(false);
    }
    // |mpv_render_context_free| 返回后 libmpv 不会再调用更新回调，
    // 此时才能释放回调上下文。它在析构开始后仍可能被在途回调读到，
    // 所以必须留到这一刻再 delete。
    delete render_context_data_;
    render_context_data_ = nullptr;
    {
      std::lock_guard<std::mutex> lock(textures_mutex_);
      texture_variants_.clear();
      textures_.clear();
      pixel_buffer_textures_.clear();
      // 渲染上下文释放之后才能销毁 EGL/D3D 纹理与上下文。
      surface_manager_.reset(nullptr);
    }
    release_promise.set_value();
  });
  release_promise.get_future().wait();
}

void VideoOutput::AttachUpdateCallback() {
  // 更新回调由 mpv 的线程调用，不能直接访问 VideoOutput。
  // 上下文只持有 lifetime_、线程池与 owner 指针，是否允许访问 owner
  // 由 lifetime_->accepting 决定。
  render_context_data_ =
      new RenderContext(lifetime_, thread_pool_ref_, this);
  mpv_render_context_set_update_callback(render_context_,
                                         &VideoOutput::OnRenderUpdate,
                                         render_context_data_);
}

void VideoOutput::OnRenderUpdate(void* context) {
  auto render_context = static_cast<RenderContext*>(context);
  if (render_context == nullptr || render_context->lifetime == nullptr) {
    return;
  }
  auto lifetime = render_context->lifetime;
  // 在门闩内登记操作；析构已开始时直接返回，绝不接触 owner。
  if (!TryStartOperation(lifetime)) {
    return;
  }
  auto owner = render_context->owner;
  try {
    render_context->thread_pool->Post(
        [lifetime, owner]() { owner->RunRenderCycle(lifetime); });
  } catch (...) {
    // 线程池已停止：回滚登记，避免析构线程永久等待。
    FinishOperation(lifetime);
  }
}

bool VideoOutput::TryStartOperation(
    const std::shared_ptr<Lifetime>& lifetime) {
  std::lock_guard<std::mutex> lock(lifetime->mutex);
  if (!lifetime->accepting) {
    return false;
  }
  lifetime->pending_operations++;
  return true;
}

void VideoOutput::FinishOperation(
    const std::shared_ptr<Lifetime>& lifetime) {
  std::lock_guard<std::mutex> lock(lifetime->mutex);
  lifetime->pending_operations--;
  lifetime->cv.notify_all();
}

void VideoOutput::PostOperation(std::function<void()> operation) {
  auto lifetime = lifetime_;
  if (!TryStartOperation(lifetime)) {
    return;
  }
  try {
    thread_pool_ref_->Post([lifetime, operation = std::move(operation)]() {
      bool disposed;
      {
        std::lock_guard<std::mutex> lock(lifetime->mutex);
        disposed = lifetime->disposed;
      }
      if (!disposed) {
        // 析构期间不执行，也不再访问捕获的 this。
        operation();
      }
      std::lock_guard<std::mutex> lock(lifetime->mutex);
      lifetime->pending_operations--;
      lifetime->cv.notify_all();
    });
  } catch (...) {
    FinishOperation(lifetime);
  }
}

void VideoOutput::RunRenderCycle(
    const std::shared_ptr<Lifetime>& lifetime) {
  bool disposed;
  {
    std::lock_guard<std::mutex> lock(lifetime->mutex);
    disposed = lifetime->disposed;
  }
  if (!disposed) {
    try {
      CheckAndResize();
      Render();
    } catch (...) {
      // 渲染失败不应阻塞析构等待；下一帧回调会重试。
    }
  }
  FinishOperation(lifetime);
}

void VideoOutput::RunResizeOperation(
    const std::shared_ptr<Lifetime>& lifetime,
    int64_t required_width,
    int64_t required_height) {
  bool disposed;
  {
    std::lock_guard<std::mutex> lock(lifetime->mutex);
    disposed = lifetime->disposed;
  }
  if (!disposed) {
    if (!destroyed_.load()) {
      ResizeNow(required_width, required_height);
    }
  }
  FinishOperation(lifetime);
}

void VideoOutput::Render() {
  // 不能用 |texture_id_| 决定要不要渲染。
  //
  // mpv 的渲染 API 是拉取式的：更新回调只表示“有帧待渲染”，必须调用
  // |mpv_render_context_render| 之后才会继续收到下一次回调。纹理重建期间
  // （|Resize| 先把 |texture_id_| 置 0，等 Flutter 注销旧纹理后才创建新纹理）
  // 旧实现直接丢弃所有帧，mpv 因此停止推送更新；新纹理注册后不会有任何
  // 回调，画面就停在新纹理未初始化的内容上，表现为整片蓝色，直到切全屏或
  // 改滤镜再次触发渲染才恢复。这里保持持续渲染，只在有纹理时才通知 Flutter。
  if (render_context_ == nullptr) {
    return;
  }
  // H/W
  if (surface_manager_ != nullptr) {
    surface_manager_->Draw([&]() {
      mpv_opengl_fbo fbo{
          0,
          surface_manager_->width(),
          surface_manager_->height(),
          0,
      };
      mpv_render_param params[]{
          {MPV_RENDER_PARAM_OPENGL_FBO, &fbo},
          {MPV_RENDER_PARAM_INVALID, nullptr},
      };
      mpv_render_context_render(render_context_, params);
    });
  }
  // S/W：没有已注册纹理时拿不到缓冲区尺寸，这一帧只能跳过。
  auto current_texture_id = texture_id_.load();
  if (pixel_buffer_ != nullptr && current_texture_id != 0) {
    int32_t size[2]{0, 0};
    {
      // 纹理回调在 Flutter raster 线程读写同一张表，这里必须持锁并用
      // find 判空：RegisterTexture 返回后、表项插入前回调就可能进来。
      std::lock_guard<std::mutex> lock(textures_mutex_);
      auto it = pixel_buffer_textures_.find(current_texture_id);
      if (it == pixel_buffer_textures_.end()) {
        return;
      }
      size[0] = static_cast<int32_t>(it->second->width);
      size[1] = static_cast<int32_t>(it->second->height);
    }
    auto pitch = 4 * size[0];
    mpv_render_param params[]{
        {MPV_RENDER_PARAM_SW_SIZE, size},
        {MPV_RENDER_PARAM_SW_FORMAT, "rgb0"},
        {MPV_RENDER_PARAM_SW_STRIDE, &pitch},
        {MPV_RENDER_PARAM_SW_POINTER, pixel_buffer_.get()},
        {MPV_RENDER_PARAM_INVALID, nullptr},
    };
    mpv_render_context_render(render_context_, params);
  }
  if (current_texture_id != 0) {
    try {
      // Notify Flutter that a new frame is available.
      registrar_->texture_registrar()->MarkTextureFrameAvailable(
          current_texture_id);
    } catch (...) {
      // Prevent any redundant exceptions if the texture is unregistered etc.
    }
  }
}

void VideoOutput::SetTextureUpdateCallback(
    std::function<void(int64_t, int64_t, int64_t)> callback) {
  texture_update_callback_ = callback;
  texture_update_callback_(texture_id_.load(), GetVideoWidth(),
                           GetVideoHeight());
}

void VideoOutput::SetSize(std::optional<int64_t> width,
                          std::optional<int64_t> height) {
  PostOperation([this, width, height]() {
    if (width.has_value()) {
      // H/W
      if (surface_manager_ != nullptr) {
        width_ = width.value();
      }
      // S/W
      if (pixel_buffer_ != nullptr) {
        // Limit width if software rendering is being used.
        width_ = std::clamp(width.value(), static_cast<int64_t>(0),
                            static_cast<int64_t>(SW_RENDERING_MAX_WIDTH));
      }
    } else {
      width_ = std::nullopt;
    }
    if (height.has_value()) {
      // H/W
      if (surface_manager_ != nullptr) {
        height_ = height.value();
      }
      // S/W
      if (pixel_buffer_ != nullptr) {
        // Limit width if software rendering is being used.
        height_ = std::clamp(height.value(), static_cast<int64_t>(0),
                             static_cast<int64_t>(SW_RENDERING_MAX_HEIGHT));
      }
    } else {
      height_ = std::nullopt;
    }
    // 目标尺寸变化后立刻按新尺寸重建纹理；不能只等下一帧回调。
    // 暂停播放、或正好卡在纹理注销窗口里时不会再有帧回调，输出纹理会一直
    // 停在旧尺寸或未初始化内容上。这里立即重建，并主动渲染一帧，保证新纹理
    // 一注册就有画面。
    CheckAndResize();
    Render();
  });
}

void VideoOutput::CheckAndResize() {
  const int64_t current_texture_id = texture_id_.load();
  // 正在等待旧纹理注销时不做任何 resize，避免重复重建。
  if (current_texture_id == 0) {
    return;
  }
  // Check if a new texture with different dimensions is needed.
  auto required_width = GetVideoWidth(), required_height = GetVideoHeight();
  if (required_width < 1 || required_height < 1) {
    // Invalid.
    return;
  }
  int64_t current_width = -1, current_height = -1;
  if (surface_manager_ != nullptr) {
    current_width = surface_manager_->width();
    current_height = surface_manager_->height();
  }
  if (pixel_buffer_ != nullptr) {
    std::lock_guard<std::mutex> lock(textures_mutex_);
    auto it = pixel_buffer_textures_.find(current_texture_id);
    if (it == pixel_buffer_textures_.end()) {
      return;
    }
    current_width = it->second->width;
    current_height = it->second->height;
  }
  // Currently rendered video output dimensions.
  // Either H/W or S/W rendered.
  assert(current_width > 0);
  assert(current_height > 0);
  if (required_width == current_width && required_height == current_height) {
    // No creation of new texture required.
    return;
  }
  Resize(required_width, required_height);
}

void VideoOutput::Resize(int64_t required_width, int64_t required_height) {
  std::cout << required_width << " " << required_height << std::endl;
  if (texture_id_.load() == 0) {
    ResizeNow(required_width, required_height);
    return;
  }

  // 旧实现先注销纹理，紧接着就 resize 底层 surface；此时 Flutter 可能
  // 还在使用旧的 DXGI 共享纹理，切换分辨率会偶发访问冲突。
  // 这里把重建推迟到注销回调之后，确保旧纹理已经被 Flutter 释放。
  auto lifetime = lifetime_;
  // 注销回调可能在 VideoOutput 析构期间才触发，必须单独登记一次操作。
  if (!TryStartOperation(lifetime)) {
    return;
  }
  const int64_t id = texture_id_.exchange(0);
  registrar_->texture_registrar()->UnregisterTexture(
      id, [this, lifetime, id, required_width, required_height]() {
        bool disposed;
        {
          std::lock_guard<std::mutex> lock(lifetime->mutex);
          disposed = lifetime->disposed;
        }
        if (!disposed) {
          std::cout << "media_kit: VideoOutput: Free Texture: " << id
                    << std::endl;
          std::lock_guard<std::mutex> lock(textures_mutex_);
          texture_variants_.erase(id);
          // H/W
          textures_.erase(id);
          // S/W
          pixel_buffer_textures_.erase(id);
        }
        if (disposed) {
          FinishOperation(lifetime);
          return;
        }
        try {
          thread_pool_ref_->Post([this, lifetime, required_width,
                                  required_height]() {
            RunResizeOperation(lifetime, required_width, required_height);
          });
        } catch (...) {
          FinishOperation(lifetime);
        }
      });
}

void VideoOutput::ResizeNow(int64_t required_width, int64_t required_height) {
  if (texture_id_.load() != 0) {
    return;
  }
  // H/W
  if (surface_manager_ != nullptr) {
    // Destroy internal ID3D11Texture2D & EGLSurface & create new with updated
    // dimensions while preserving previous EGLDisplay & EGLContext.
    surface_manager_->SetSize(static_cast<int32_t>(required_width),
                              static_cast<int32_t>(required_height));
    auto texture = std::make_unique<FlutterDesktopGpuSurfaceDescriptor>();
    texture->struct_size = sizeof(FlutterDesktopGpuSurfaceDescriptor);
    texture->handle = surface_manager_->handle();
    texture->width = texture->visible_width = surface_manager_->width();
    texture->height = texture->visible_height = surface_manager_->height();
    texture->release_context = nullptr;
    texture->release_callback = [](void*) {};
    texture->format = kFlutterDesktopPixelFormatBGRA8888;
    auto texture_variant =
        std::make_unique<flutter::TextureVariant>(flutter::GpuSurfaceTexture(
            kFlutterDesktopGpuSurfaceTypeDxgiSharedHandle, [this](auto, auto) {
              std::lock_guard<std::mutex> lock(textures_mutex_);
              const int64_t id = texture_id_.load();
              auto it = textures_.find(id);
              if (id != 0 && it != textures_.end()) {
                surface_manager_->Read();
                return it->second.get();
              }
              return (FlutterDesktopGpuSurfaceDescriptor*)nullptr;
            }));
    // Register new texture.
    const int64_t id =
        registrar_->texture_registrar()->RegisterTexture(texture_variant.get());
    texture_id_.store(id);
    std::cout << "media_kit: VideoOutput: Create Texture: " << id
              << std::endl;
    {
      std::lock_guard<std::mutex> lock(textures_mutex_);
      textures_.emplace(std::make_pair(id, std::move(texture)));
      texture_variants_.emplace(
          std::make_pair(id, std::move(texture_variant)));
    }
    // 先渲染当前帧，再通知 Flutter 新纹理尺寸。
    // 顺序反过来会让 Flutter 先显示一张还没画过的新纹理（整片空白/蓝色），
    // 暂停状态下甚至永远不会再更新。
    Render();
    // Notify public texture update callback.
    texture_update_callback_(id, required_width, required_height);
  }
  // S/W
  if (pixel_buffer_ != nullptr) {
    auto pixel_buffer_texture = std::make_unique<FlutterDesktopPixelBuffer>();
    pixel_buffer_texture->buffer = pixel_buffer_.get();
    pixel_buffer_texture->width = required_width;
    pixel_buffer_texture->height = required_height;
    pixel_buffer_texture->release_context = nullptr;
    pixel_buffer_texture->release_callback = [](void*) {};
    auto texture_variant = std::make_unique<flutter::TextureVariant>(
        flutter::PixelBufferTexture([this](auto, auto) {
          std::lock_guard<std::mutex> lock(textures_mutex_);
          const int64_t id = texture_id_.load();
          auto it = pixel_buffer_textures_.find(id);
          if (id != 0 && it != pixel_buffer_textures_.end()) {
            return it->second.get();
          }
          return (FlutterDesktopPixelBuffer*)nullptr;
        }));
    // Register new texture.
    const int64_t id =
        registrar_->texture_registrar()->RegisterTexture(texture_variant.get());
    texture_id_.store(id);
    std::cout << "media_kit: VideoOutput: Create Texture: " << id
              << std::endl;
    {
      std::lock_guard<std::mutex> lock(textures_mutex_);
      pixel_buffer_textures_.emplace(
          std::make_pair(id, std::move(pixel_buffer_texture)));
      texture_variants_.emplace(
          std::make_pair(id, std::move(texture_variant)));
    }
    // 软件渲染同样是先画一帧再通知尺寸，避免 Flutter 先显示空缓冲。
    Render();
    // Notify public texture update callback.
    texture_update_callback_(id, required_width, required_height);
  }
}

bool VideoOutput::ReadVideoOutParams(int64_t& display_width,
                                    int64_t& display_height,
                                    int64_t& rotation) {
  // mpv_node 必须零初始化：属性不存在时 mpv_get_property 会返回错误，
  // 不会写入结构体；不初始化就可能把栈垃圾当成有效格式。
  mpv_node params{};
  if (mpv_get_property(handle_, "video-out-params", MPV_FORMAT_NODE, &params) <
      0) {
    return false;
  }

  int64_t dw = 0, dh = 0, rotate = 0;
  const bool is_map =
      params.format == MPV_FORMAT_NODE_MAP && params.u.list != nullptr;
  if (is_map) {
    for (int32_t i = 0; i < params.u.list->num; i++) {
      char* key = params.u.list->keys[i];
      auto value = params.u.list->values[i];
      if (value.format == MPV_FORMAT_INT64) {
        if (strcmp(key, "dw") == 0) {
          dw = value.u.int64;
        }
        if (strcmp(key, "dh") == 0) {
          dh = value.u.int64;
        }
        if (strcmp(key, "rotate") == 0) {
          rotate = value.u.int64;
        }
      }
    }
  }
  // 无论格式是否为 MAP 都要释放：字符串等嵌套内容可能已经分配。
  mpv_free_node_contents(&params);

  if (!is_map) {
    return false;
  }
  display_width = dw;
  display_height = dh;
  rotation = rotate;
  return true;
}

int64_t VideoOutput::GetVideoWidth() {
  // Fixed width.
  if (width_) {
    return width_.value();
  }
  int64_t display_width = 0, display_height = 0, rotation = 0;
  if (!ReadVideoOutParams(display_width, display_height, rotation)) {
    return 0;
  }

  int64_t width = rotation == 0 || rotation == 180 ? display_width
                                                  : display_height;
  int64_t height = rotation == 0 || rotation == 180 ? display_height
                                                   : display_width;

  if (pixel_buffer_ != nullptr) {
    // Make sure |width| & |height| fit between |SW_RENDERING_MAX_WIDTH| &
    // |SW_RENDERING_MAX_HEIGHT| while maintaining aspect-ratio.
    if (width >= SW_RENDERING_MAX_WIDTH) {
      return SW_RENDERING_MAX_WIDTH;
    }
    if (height >= SW_RENDERING_MAX_HEIGHT && height > 0) {
      // 先转 double 再四舍五入：整数除法会把竖屏视频的宽度算成 0，
      // 底层纹理就不会重建，表现为黑屏。
      return std::max<int64_t>(
          1, static_cast<int64_t>(std::llround(
                 static_cast<double>(width) * SW_RENDERING_MAX_HEIGHT /
                 static_cast<double>(height))));
    }
  }

  return width;
}

int64_t VideoOutput::GetVideoHeight() {
  // Fixed height.
  if (height_) {
    return height_.value();
  }
  int64_t display_width = 0, display_height = 0, rotation = 0;
  if (!ReadVideoOutParams(display_width, display_height, rotation)) {
    return 0;
  }

  int64_t width = rotation == 0 || rotation == 180 ? display_width
                                                  : display_height;
  int64_t height = rotation == 0 || rotation == 180 ? display_height
                                                   : display_width;

  if (pixel_buffer_ != nullptr) {
    // Make sure |width| & |height| fit between |SW_RENDERING_MAX_WIDTH| &
    // |SW_RENDERING_MAX_HEIGHT| while maintaining aspect-ratio.
    if (height >= SW_RENDERING_MAX_HEIGHT) {
      return SW_RENDERING_MAX_HEIGHT;
    }
    if (width >= SW_RENDERING_MAX_WIDTH && width > 0) {
      return std::max<int64_t>(
          1, static_cast<int64_t>(std::llround(
                 static_cast<double>(height) * SW_RENDERING_MAX_WIDTH /
                 static_cast<double>(width))));
    }
  }

  return height;
}
