# Atsume

Windows 本地优先的内容聚合、搜索与播放应用。

Atsume 通过本地内容源脚本和本机浏览器验证，把不同来源的番剧、影视、小说、漫画和图库内容放到一个桌面入口里；搜索、播放、收藏、观看记录和脚本运行都不依赖 Atsume 自建的远程业务服务器。

> 当前版本：`0.1.0-alpha`。这是公开测试前的 Alpha，不保证第三方内容源长期可用，也不保证所有内容类型都有完整体验。

## 已实现

- 发现页：番剧放送表、本季热门、继续观看、影视最近更新、往季番剧。
- 搜索：番剧、影视、小说、漫画；可按来源和内容类型筛选。
- 作品详情：概览、标签、角色、选集、来源探测和播放入口。
- 剧场播放器：media_kit + libmpv，支持 HLS、本地媒体代理、弹幕、倍速、全屏和截图。
- 超分：番剧 Anime4K 着色器；影视 RTX VSR（需要支持的显卡和驱动，失败会回退）。
- 图库：图片浏览、下载和本地代理。
- 收藏与观看记录：想看 / 在看 / 看过，按内容类型筛选。
- 下载目录：扫描本地已下载的图片和视频，按作品分目录展示。
- 脚本工坊：脚本生成、静态检查、AI 审查、沙箱测试、质量评估、应用、修订历史和回滚。
- 人机验证：需要时拉起本机 Chrome/Edge，用户完成验证后回读该站点 Cookie。
- 本地数据：SQLite 单文件数据库，版本化迁移。

## 当前限制

- 小说、漫画目前只有搜索、详情和目录，章节点击交给系统浏览器，没有内置阅读器。
- AI 助手只有后端接口和工具注册，客户端页面尚未开放；Alpha 顶栏不显示入口。
- 第三方站点可能限流、改版、换 CDN 或要求验证，软件不能承诺源永久可用。
- 脚本工坊的 AI 生成和试跑阶段不会注入已保存的登录凭据；需要登录的站点请在应用脚本后从真实入口验证。
- 播放和超分场景的内存尚未完成系统实测；完整页面空闲内存约 500~580MB，略高于 500MB 目标。
- 安装包默认安装到用户级程序目录 `%LOCALAPPDATA%\Programs\Atsume`，安装向导里可以改成任意可写目录；运行数据统一放在 `%APPDATA%\Atsume`，与安装目录分离，覆盖安装不会丢数据。
- 当前没有正式代码签名，Windows SmartScreen 可能提示未知发布者。

## 技术栈

- Flutter 3.50（Windows 桌面客户端）
- media_kit + libmpv（播放、纹理输出、Anime4K / RTX VSR）
- Spring Boot 3 + JDK 17（本地后端）
- SQLite（本地业务数据）
- Caffeine（本地缓存）
- LangChain4j + OpenAI 兼容远程模型（脚本工坊，可选）
- 本机 Chrome/Edge + CDP（人机验证）

## 开发与构建

### 环境

- Windows 10/11 x64
- JDK 17
- Maven 3.9+
- Flutter 3.50+
- Visual Studio 2022 C++ 生成工具（Flutter Windows 构建需要）

### 验证后端

```powershell
mvn test
```

### 验证客户端

```powershell
cd client
flutter analyze
flutter test
```

### 构建客户端

```powershell
cd client
flutter build windows --release
```

### 生成发布包

```powershell
powershell -ExecutionPolicy Bypass -File scripts\package-windows.ps1
```

脚本会完成：

1. `mvn -DskipTests package` 生成后端 jar；
2. `flutter build windows --release` 构建客户端；
3. 用 jlink 生成精简 JRE；
4. 整理 `dist\Atsume-<版本>`；
5. 生成免安装 ZIP；
6. 用 NSIS 生成安装包和 SHA-256。

首次生成安装包需要 NSIS。脚本默认查找 `.cache\tools\nsis\Bin\makensis.exe`，也可以把 `makensis` 加入 `PATH`；
找不到时脚本会直接失败；只出免安装 ZIP 时加 `-SkipInstaller`。

## 运行

安装包或免安装 ZIP 解压后运行 `atsume.exe`。

默认数据目录是 `%APPDATA%\Atsume`（即 `C:\Users\<用户名>\AppData\Roaming\Atsume`），包含：

- `atsume.db`：SQLite 数据库；
- `logs/`：客户端日志 `client.log`、后端进程日志 `backend.log`、后端应用日志 `atsume.log`；
- `cache/`：启动页使用的上次发现页快照；
- `browser-profiles/`：人机验证浏览器配置；
- `tmp/`：临时文件；
- `screenshots/`：播放器截图；
- `shaders/`：运行时着色器缓存。

数据放在用户目录而不是安装目录，是为了覆盖安装、卸载重装或换安装位置时保留收藏、观看记录和设置。

改名前的数据目录 `%APPDATA%\NexusSearch` 不会再被读取；需要保留旧数据时，把其中的
`nexus.db*` 复制成 `%APPDATA%\Atsume\atsume.db*` 即可（旧目录可以留着当备份）。

读不到 `APPDATA` 时会退回程序目录下的 `atsume-data`，保证仍能启动；两个候选目录都不可写时会弹窗说明原因并退出，不会留下没有窗口的进程。

可以用环境变量覆盖：

```powershell
$env:ATSUME_DATA_DIR = "D:\AtsumeData"
$env:ATSUME_BACKEND_PORT = "17890"
```

`ATSUME_BACKEND_PORT` 只是首选端口；被占用时会自动改用系统分配的空闲回环端口。

后端只监听 `127.0.0.1`。就绪检查（默认端口）：

```text
http://127.0.0.1:17890/api/system/ready
```

业务接口还要求启动器每次启动生成的进程内令牌（`X-Atsume-Token`），令牌不落盘、不进日志，
外部进程无法直接调用；实际端口可查看 `logs/client.log` 中的“后端就绪”记录。

## 日志与诊断

设置页提供「复制诊断报告」和「打开日志目录」。诊断报告只包含最近的应用日志和运行环境，
Cookie、Token、API Key 会被替换为 `***`，可以直接粘贴到 Issue。

日志轮转策略：

- `client.log`：单文件 4MB，保留一个历史文件；
- `backend.log`：单文件 8MB，保留一个历史文件；
- `atsume.log`：按天和 20MB 轮转，保留 7 天，总上限 120MB；
- `atsume-error.log`：只记录 ERROR，便于单独反馈。

## 目录

| 目录 | 说明 |
|---|---|
| `client/` | Flutter Windows 客户端 |
| `client/lib/` | 页面、播放器、数据访问和本地状态 |
| `src/` | Spring Boot 本地后端 |
| `src/main/resources/db/sqlite/` | SQLite 建表和版本迁移 |
| `src/main/resources/scripts/` | 内置内容源脚本 |
| `scripts/package-windows.ps1` | Windows 发布包脚本 |
| `scripts/installer/atsume.nsi` | NSIS 安装包脚本 |
| `vendor/mpv/` | 随包 libmpv 二进制和版本说明 |
| `packages/media_kit_video/` | 本地修补的 media_kit_video |

旧 Tauri（`desktop/`）和 Vue（`frontend/`）实现已从仓库移除，当前构建和运行只使用 `client/` 与 `src/`。

## 许可证

Atsume 以 **GNU General Public License v3.0** 发布，见 [LICENSE](./LICENSE)。

选择 GPL-3.0 的原因是随包 `libmpv-2.dll` 按 GPL 发布；MPL-2.0/Apache-2.0 与当前二进制不兼容。
如果将来换成 LGPL 版 libmpv，可以再评估更宽松的许可证。

随包组件和许可证说明见 [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md)。

Copyright (C) 2026 Atsume contributors.

## 规划

当前阶段和后续路线见 [DESKTOP_PLAN.md](./DESKTOP_PLAN.md) 第 15 节。

## 参与

- 开发与提交规范见 [CONTRIBUTING.md](./CONTRIBUTING.md)；
- 安全问题报告方式见 [SECURITY.md](./SECURITY.md)。
