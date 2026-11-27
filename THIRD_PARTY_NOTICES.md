# 第三方组件与许可证

Atsume 以 GPL-3.0 发布，见 [LICENSE](./LICENSE)。本文件列出随包分发的第三方组件、许可证和源码位置。

## libmpv

| 项目 | 内容 |
|---|---|
| 文件 | `libmpv-2.dll` |
| 版本 | `v0.42.0-102-g9c3a0f903` |
| 大小 | 102,753,792 字节 |
| SHA-256 | `D5C647C28A814557241B07592B99BA19990CCF82339095DF129ACD60B641B757` |
| 许可证 | GPL |
| 源码 | <https://github.com/mpv-player/mpv>，提交 `9c3a0f903` |

随包 libmpv 内含 FFmpeg，按 GPL 处理，源码见 <https://ffmpeg.org/download.html>。

Atsume 源码：<https://github.com/kawaii-yileina/atsume>。

## Flutter 与 Windows 原生库

发布目录包含：

- `flutter_windows.dll`
- `d3dcompiler_47.dll`
- `libEGL.dll`、`libGLESv2.dll`
- `vk_swiftshader.dll`
- `vulkan-1.dll`
- `WebView2Loader.dll`
- `zlib.dll`
- media_kit 相关插件 DLL

这些文件来自 Flutter、ANGLE、SwiftShader、Vulkan Loader、WebView2 和 media_kit。Flutter SDK 使用 BSD-3-Clause。`d3dcompiler_47.dll` 和 `WebView2Loader.dll` 是 Microsoft 再分发组件，使用时需遵守对应 SDK 和运行时的条款。

Flutter 构建会生成 `data/flutter_assets/NOTICES.Z`，其中包含 Flutter SDK 和 pub 依赖的许可证文本。发布包必须保留这个文件。

## Dart 依赖

主要依赖：

- `flutter_riverpod`
- `media_kit`、`media_kit_video`、`media_kit_libs_windows_video`
- `canvas_danmaku`
- `flutter_svg`
- `window_manager`
- `webview_windows`
- `file_selector`
- `path`
- `cupertino_icons`

这些依赖以 MIT、BSD、Apache 类许可证为主，完整文本以 `NOTICES.Z` 为准。

## 界面素材

`client/assets/images/danmaku_on.svg`、`danmaku_off.svg`、`danmaku_setting.svg` 来自 [Kazumi](https://github.com/Predidit/Kazumi)，只调整了描边颜色。Kazumi 以 GPL-3.0 发布。

## 超分着色器

`client/assets/shaders/anime4k/` 下的 GLSL 文件来自 [Anime4K](https://github.com/bloc97/Anime4K)，使用 MIT 许可证。许可证文本保留在同目录的 `LICENSE-Anime4K.txt`。

## 本地修补的 media_kit_video

`packages/media_kit_video/` 是 `media_kit_video 2.0.1` 的本地副本，上游使用 MIT 许可证。修改集中在：

- `windows/video_output.cc`、`windows/video_output.h`：纹理重建顺序、渲染上下文释放、纹理重建期间的帧提交；
- `lib/src/video_controller/native_video_controller/real.dart`：显式输出尺寸不被视频分辨率覆盖。

修改内容在同一份源码中可见，重新分发时请保留上游版权头。

## Java 依赖

后端使用 Maven 管理依赖，运行时约 111 个第三方组件，多数为 Apache-2.0、MIT 或 BSD 类许可证。

需要单独保留声明的组件：

| 组件 | 许可证 |
|---|---|
| Logback | EPL-1.0 / LGPL-2.1 |
| JSQLParser | LGPL-2.1 / Apache-2.0 |
| Jakarta Annotations | EPL-2.0 / GPL-2.0 CPE |
| Rhino | MPL-2.0 |
| Hutool | Mulan PSL v2 |
| GraalVM JavaScript Community | UPL-1.0 / MIT |

重新生成完整清单：

```powershell
mvn org.codehaus.mojo:license-maven-plugin:2.4.0:add-third-party "-Dlicense.excludedScopes=test"
```

报告输出到 `target/generated-sources/license/THIRD-PARTY.txt`。

## 运行时

安装包内的 JRE 由 Eclipse Temurin 17 通过 `jlink` 生成，许可证为 GPLv2 with Classpath Exception。

## 发布包要求

安装包和免安装 ZIP 需要保留 `LICENSE`、本文件和 `data/flutter_assets/NOTICES.Z`。
