# Atsume

Windows 上的本地优先内容聚合工具。用一份桌面客户端，把番剧、影视、小说、漫画和图库的搜索、播放、收藏放在同一个入口里。

Atsume 不在远端跑业务服务。客户端启动时带起一个只监听本机回环地址的 Spring Boot 后端，业务数据存成单个 SQLite 文件。内容来自内容源脚本，脚本直接抓取第三方站点；需要人机验证时，Atsume 拉起本机已安装的 Chrome 或 Edge，等你完成验证后回读该站点的 Cookie。

> 版本 `0.1.0-alpha`，还在公开测试前。第三方站点随时可能改版、限流或要求验证，软件无法保证某个源长期可用。

## 功能

- 发现页：番剧放送表、本季热门、继续观看、影视最近更新、往季番剧。
- 搜索：番剧、影视、小说、漫画，可以按来源和内容类型筛选。
- 作品详情：概览、标签、角色、选集、来源探测，以及播放入口。
- 剧场播放器：media_kit + libmpv，支持 HLS、本地媒体代理、弹幕、倍速、全屏和截图。
- 超分：番剧走 Anime4K 着色器，影视走 RTX VSR。RTX VSR 需要支持的显卡和驱动，条件不满足时会自动回退。
- 图库：图片浏览、下载，以及解决跨域问题的本地代理。
- 收藏与观看记录：想看、在看、看过，按内容类型筛选。
- 下载目录：扫描本地已下载的图片和视频，按作品分目录展示。
- 脚本工坊：脚本生成、静态检查、AI 审查、沙箱测试、质量评估、应用、修订历史和回滚。AI 部分使用可选的 OpenAI 兼容远程模型。
- 人机验证：复用本机 Chrome 或 Edge，不打包 Chromium。
- 本地数据：SQLite 单文件存储，带版本化迁移。

## 当前限制

- 小说和漫画只有搜索、详情和目录，点章节会交给系统浏览器，没有内置阅读器。
- AI 助手只有后端接口和工具注册，客户端页面还没开放，Alpha 版顶栏不显示入口。
- 脚本工坊在 AI 生成和试跑阶段不会注入已保存的登录凭据。需要登录的站点，请先应用脚本，再从真实入口验证。
- 没有正式代码签名，Windows SmartScreen 可能提示未知发布者。
- `0.1.0-alpha` 实测：安装包约 155 MB，免安装 ZIP 约 180 MB，空闲内存约 460 MB。播放和超分场景的内存还没做系统实测。

## 技术栈

- Flutter 3.50（Windows 桌面客户端）
- media_kit + libmpv（播放、纹理输出、Anime4K / RTX VSR）
- Spring Boot 3 + JDK 17（本地后端）
- SQLite（业务数据）、Caffeine（本地缓存）
- LangChain4j + OpenAI 兼容模型（脚本工坊，可选）
- 本机 Chrome / Edge + CDP（人机验证）

## 构建

### 环境

- Windows 10 / 11 x64
- JDK 17
- Maven 3.9+
- Flutter 3.50+
- Visual Studio 2022 的“使用 C++ 的桌面开发”工作负载（Flutter Windows 构建需要）

### 准备 libmpv

仓库不带 `libmpv-2.dll`。这个文件按 GPL 发布，大小约 98 MB，不适合放进 Git 仓库，但构建和运行都离不开它。

最省事的方式是运行下载脚本：

```powershell
powershell -ExecutionPolicy Bypass -File scripts\fetch-libmpv.ps1
```

脚本从 Atsume 的 Releases 下载固定版本 `v0.42.0-102-g9c3a0f903`，校验 SHA-256 后放到：

```text
vendor/mpv/windows-x64/libmpv-2.dll
```

文件已存在且校验通过时，脚本会直接跳过；`package-windows.ps1` 发现文件缺失也会自动调用它。网络受限时可以用 `-Url` 或环境变量 `ATSUME_LIBMPV_URL` 指向镜像。

也可以手动下载后放到同一路径。备选来源是 [media-kit 的预编译发布](https://github.com/media-kit/libmpv-win32-video-cmake/releases)，`mpv-dev-x86_64-*.7z` 解压后包含 `libmpv-2.dll`。那份是较新的构建，和 `0.1.0-alpha` 使用的版本不同，SHA-256 见 [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md)；换版本后请至少跑一遍播放、HLS 和超分。

`media_kit_libs_windows_video` 在构建时提供的是 libmpv 0.36 的头文件和导入库，运行时要的是这份 0.42 DLL。发布目录里只能有一份 `libmpv-2.dll`，两份同名文件同时存在会直接崩溃。

文件缺失时，CMake 会直接报错并提示这个路径，不会生成一个能启动但播不了视频的包。

### 后端

```powershell
mvn test
mvn -DskipTests package
```

产物是 `target/atsume.jar`。

### 客户端

```powershell
cd client
flutter pub get
flutter analyze
flutter test
flutter build windows --release
```

客户端使用仓库内的 `packages/media_kit_video`（`media_kit_video 2.0.1` 的副本），修补了 Windows 上切换分辨率时的纹理重建顺序、输出尺寸覆盖和渲染上下文释放问题。构建时会自动使用这份副本，不需要额外配置。补丁范围和升级注意事项见 [ATSUME_PATCH.md](./packages/media_kit_video/ATSUME_PATCH.md)。

### 打包

```powershell
powershell -ExecutionPolicy Bypass -File scripts\package-windows.ps1
```

脚本会依次完成：

1. 检查 libmpv，缺失时先下载并校验；
2. `mvn -DskipTests package` 生成后端 jar；
3. `flutter build windows --release` 构建客户端；
4. 用 jlink 生成精简 JRE；
5. 整理 `dist\Atsume-<版本>` 发布目录；
6. 生成免安装 ZIP；
7. 用 NSIS 生成安装包和 SHA-256。

Maven、pub、Gradle、NuGet 的缓存都写在项目内的 `.cache\`，不会占用 C 盘用户目录。

第一次生成安装包需要 NSIS。脚本先找 `.cache\tools\nsis\Bin\makensis.exe`，再找 `PATH` 里的 `makensis`，都找不到就报错退出。只出免安装 ZIP 时加 `-SkipInstaller`：

```powershell
powershell -ExecutionPolicy Bypass -File scripts\package-windows.ps1 -SkipInstaller
```

## 运行与数据

安装包默认装到 `%LOCALAPPDATA%\Programs\Atsume`，安装向导里可以改到任意可写目录。免安装 ZIP 解压后直接运行 `atsume.exe`。

运行数据统一放在 `%APPDATA%\Atsume`，和安装目录分开，覆盖安装、卸载重装都不会丢：

- `atsume.db`：SQLite 数据库
- `logs/`：客户端和后端日志
- `cache/`：启动页使用的发现页快照
- `browser-profiles/`：人机验证浏览器配置
- `tmp/`：临时文件
- `screenshots/`：播放器截图
- `shaders/`：运行时着色器缓存

读不到 `APPDATA` 时，会退到程序目录下的 `atsume-data`。两个候选目录都写不了时，程序会弹窗说明原因再退出，不会留下一个没有窗口的进程。

两个环境变量可以覆盖默认值：

```powershell
$env:ATSUME_DATA_DIR = "D:\AtsumeData"
$env:ATSUME_BACKEND_PORT = "17890"
```

`ATSUME_BACKEND_PORT` 只是首选端口，被占用时会改用系统分配的空闲回环端口。

后端只监听 `127.0.0.1`。默认端口下的就绪检查地址：

```text
http://127.0.0.1:17890/api/system/ready
```

业务接口还要求启动器每次启动生成的进程内令牌 `X-Atsume-Token`。令牌不落盘、不进日志，外部进程无法直接调用。实际端口可以看 `logs/client.log` 里的“后端就绪”记录。

## 日志与诊断

设置页提供“复制诊断报告”和“打开日志目录”。诊断报告只包含最近的应用日志和运行环境，Cookie、Token、API Key 会替换成 `***`，可以直接贴进 Issue。

轮转策略：

- `client.log`：单文件 4 MB，保留一个历史文件；
- `backend.log`：单文件 8 MB，保留一个历史文件；
- `atsume.log`：按天或 20 MB 轮转，保留 7 天，总量上限 120 MB；
- `atsume-error.log`：只记 ERROR，方便单独反馈。

## 目录

| 目录 | 说明 |
|---|---|
| `client/` | Flutter Windows 客户端 |
| `client/lib/` | 页面、播放器、数据访问和本地状态 |
| `src/` | Spring Boot 本地后端 |
| `src/main/resources/db/sqlite/` | SQLite 建表和版本迁移 |
| `src/main/resources/scripts/` | 内置内容源脚本 |
| `packages/media_kit_video/` | 本地修补的 media_kit_video |
| `scripts/package-windows.ps1` | Windows 发布包脚本 |
| `scripts/fetch-libmpv.ps1` | 下载并校验 libmpv |
| `scripts/installer/atsume.nsi` | NSIS 安装包脚本 |
| `vendor/mpv/` | 本机放置 libmpv 的位置，不随仓库分发 |

## 许可证

Atsume 以 **GNU General Public License v3.0** 发布，见 [LICENSE](./LICENSE)。

选 GPL-3.0 是因为随包的 `libmpv-2.dll` 按 GPL 发布，MPL-2.0 或 Apache-2.0 与这份二进制不兼容。将来如果换成 LGPL 版 libmpv，可以再评估更宽松的许可证。

随包组件和许可证说明见 [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md)。

Copyright (C) 2026 Atsume contributors.

## 参与

- 开发与提交规范见 [CONTRIBUTING.md](./CONTRIBUTING.md)；
- 安全问题报告方式见 [SECURITY.md](./SECURITY.md)。
