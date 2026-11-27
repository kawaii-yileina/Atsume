# 第三方组件与许可证说明

> 状态：0.1.0-alpha 发行前审计。项目自身许可证已确定为 GPL-3.0（见 `LICENSE`）。
> 本文只记录随包组件和已知许可证风险，不构成法律意见；正式发布前应补齐完整许可证文本。

## 1. 当前最重要的结论

随包的 `libmpv-2.dll` 按 GPL 发布，`vendor/mpv/README.md` 已经明确记录。

这意味着：

- 不能直接把整个项目按 MPL-2.0 或 Apache-2.0 发布，然后原样附带这份 libmpv；
- 最简单、风险最低的做法是**整个项目采用 GPL-3.0**，并随包提供 mpv/FFmpeg 的许可证和源码获取方式；
- 如果希望保留 MPL-2.0/Apache-2.0，需要换成 LGPL 版 libmpv，或者不随包分发 libmpv（改为用户自行安装），并重新验证播放、超分和编解码。

在许可证正式确定前，不应公开仓库的 Release 附件。

## 2. 原生二进制

### 2.1 libmpv

| 项目 | 内容 |
|---|---|
| 文件 | `libmpv-2.dll` |
| 版本 | `v0.42.0-102-g9c3a0f903` |
| 大小 | 约 98MB |
| SHA-256 | `D5C647C28A814557241B07592B99BA19990CCF82339095DF129ACD60B641B757` |
| 许可证 | GPL（见 `vendor/mpv/README.md`） |
| 上游源码 | <https://github.com/mpv-player/mpv> |
| 对应提交 | `9c3a0f903`（需在正式发布前核实并保存构建参数） |

GPL 分发需要提供对应源码或有效的书面源码获取方式。当前仓库只有二进制，没有 mpv/FFmpeg 的构建脚本和完整源码包，正式发布前必须补齐。

### 2.2 FFmpeg（位于 libmpv 内）

`libmpv-2.dll` 内部包含 FFmpeg。FFmpeg 的许可证取决于构建参数（LGPL 或 GPL）以及启用的编解码器。

当前只确认整份 libmpv 按 GPL 处理；FFmpeg 的具体版本、构建参数和源码对应关系需要在上游发布前核实，并随 GPL 源码提供方式一起说明。

### 2.3 源码获取

正式 Release 需要提供：

- Atsume 项目源码：公开仓库地址（发布时填写）；
- mpv 对应源码：<https://github.com/mpv-player/mpv>，提交 `9c3a0f903`；
- FFmpeg 源码：<https://ffmpeg.org/download.html>，版本和构建参数待核实；
- 随包二进制的构建说明或可复现脚本。

如果无法提供对应源码，就不能合规分发当前 GPL libmpv 二进制。

### 2.4 Flutter/Windows 原生 DLL

发布目录还包含：

- `flutter_windows.dll`
- `d3dcompiler_47.dll`
- `libEGL.dll`、`libGLESv2.dll`
- `vk_swiftshader.dll`
- `vulkan-1.dll`
- `WebView2Loader.dll`
- `zlib.dll`
- media_kit 相关插件 DLL

这些文件来自 Flutter、ANGLE、SwiftShader、Vulkan Loader、WebView2 和 media_kit。
其中大部分是 BSD/Apache/MIT 类许可证，但 `d3dcompiler_47.dll` 和 `WebView2Loader.dll` 属于 Microsoft 再分发组件，正式发布前需要确认对应 SDK/运行时的再分发条款，并在安装目录附上必要声明。

## 3. Flutter 与 Dart 依赖

Flutter SDK 使用 BSD-3-Clause。

Flutter 构建会自动生成 `data/flutter_assets/NOTICES.Z`，其中包含 Flutter SDK 和 pub 依赖的许可证文本。发布包必须保留这个文件。

当前主要 pub 依赖包括：

- `flutter_riverpod`
- `media_kit`、`media_kit_video`、`media_kit_libs_windows_video`
- `canvas_danmaku`
- `flutter_svg`
- `window_manager`
- `webview_windows`
- `file_selector`
- `path`
- `cupertino_icons`

这些依赖以 MIT/BSD/Apache 类许可证为主；完整文本以 `NOTICES.Z` 为准。

### 3.1 界面图形素材

`client/assets/images/danmaku_on.svg`、`danmaku_off.svg`、`danmaku_setting.svg`
来自 Kazumi（<https://github.com/Predidit/Kazumi>），三份文件只调整了描边颜色，
图形结构未改动。Kazumi 以 GPL-3.0 发布，本项目同样采用 GPL-3.0，
随仓库保留来源说明即可。

### 3.2 本地修补的 media_kit_video

`packages/media_kit_video/` 是为了修复 Windows 纹理输出问题而在仓库内直接维护的
`media_kit_video` 副本（上游 MIT）。与上游的差异集中在原生层
`windows/video_output.cc`、`windows/video_output.h`：

- 渲染回调、纹理 ID 与析构改用原子变量 + `Lifetime` 生命周期门控，
  修复析构与 mpv 回调并发导致的 use-after-free；
- `mpv_node` 读取前零初始化、读取后始终 `mpv_free_node_contents`；
- 软件渲染的等比缩放改为 `llround` 并保证最小 1 像素，修复竖屏黑屏。

这些修改在同一份源码内可见，重新分发时请保留本说明与上游版权头。

## 4. Java 后端依赖

后端使用 Maven 管理依赖。当前 `mvn dependency:tree -Dscope=runtime` 列出约 111 个第三方组件，绝大多数是 Apache-2.0、MIT 或 BSD 类许可证。

可以通过以下命令重新生成清单：

```powershell
mvn org.codehaus.mojo:license-maven-plugin:2.4.0:add-third-party "-Dlicense.excludedScopes=test"
```

报告输出：`target/generated-sources/license/THIRD-PARTY.txt`。

需要单独关注的组件：

| 组件 | 许可证 | 说明 |
|---|---|---|
| Logback | EPL-1.0 / LGPL-2.1 | 双许可证，需保留声明 |
| JSQLParser | LGPL-2.1 / Apache-2.0 | 双许可证，需保留声明 |
| Jakarta Annotations | EPL-2.0 / GPL-2.0 CPE | 需保留声明 |
| Rhino | MPL-2.0 | 文件级 Copyleft |
| Hutool | Mulan PSL v2 | 需附许可证文本 |
| GraalVM JavaScript Community | UPL-1.0 / MIT | 已从企业版 `js` 切换为 `js-community` |

### 4.1 已处理的 GraalVM 企业版问题

原 `pom.xml` 使用 `org.graalvm.polyglot:js`，会带入 `truffle-enterprise`，其许可证为
GraalVM Free Terms and Conditions（GFTC），不属于常规开源许可证，不适合作为开源发行依赖。

2026-11-24 已改为 `org.graalvm.polyglot:js-community`，依赖树中不再出现
`truffle-enterprise` 和 GFTC。`mvn test` 387 条通过。

## 5. 运行时

安装包内的 JRE 由 Eclipse Temurin 17 通过 `jlink` 生成，许可证为 GPLv2 with Classpath Exception。

早期本地开发使用 Oracle JDK 17；正式安装包已改为 Temurin，避免把 Oracle JDK 运行时随包分发。

## 6. 发行前必须补齐

- [x] 确定项目自身许可证：GPL-3.0
- [ ] 加入完整 `LICENSE` 文本
- [ ] 加入 libmpv/FFmpeg 的许可证文本和源码获取方式
- [ ] 核实 libmpv 构建参数、FFmpeg 版本和对应源码
- [ ] 生成并随包附上 Java 依赖的完整许可证清单
- [ ] 确认 Microsoft 原生 DLL 的再分发条款
- [ ] 确认安装包和免安装 ZIP 中都保留 `NOTICES.Z`、`LICENSE` 和本文件
- [ ] 公开前扫描 Git 历史中的密钥、Cookie、本地路径和用户数据
