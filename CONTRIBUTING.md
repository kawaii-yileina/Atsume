# 参与开发

Atsume 以 GPL-3.0 发布。提交代码即表示你同意按 GPL-3.0 分发该贡献，并确认你有权提交相关内容。

提交前先看一下下面的环境、libmpv 和构建步骤。没装 libmpv 时，客户端构建会直接失败。

## 开发环境

- Windows 10/11 x64
- JDK 17
- Maven 3.9+
- Flutter 3.50+
- Visual Studio 2022 的“使用 C++ 的桌面开发”工作负载

## 准备 libmpv

仓库不带 `libmpv-2.dll`，构建和运行都需要它。运行：

```powershell
powershell -ExecutionPolicy Bypass -File scripts\fetch-libmpv.ps1
```

脚本从 Releases 的 `libmpv-0.42.0` 下载 `v0.42.0-102-g9c3a0f903`，校验 SHA-256 后放到 `vendor/mpv/windows-x64/libmpv-2.dll`。文件已存在且校验通过时跳过；`package-windows.ps1` 发现缺失也会自动调用它。

也可以手动下载后放到同一路径。`0.1.0-alpha` 使用的版本是 `v0.42.0-102-g9c3a0f903`，SHA-256 见 [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md)；换版本后至少跑一遍播放、HLS 和超分。发布目录里只能有一份 `libmpv-2.dll`。

## 构建与测试

后端：

```powershell
mvn test
mvn -DskipTests package
```

客户端：

```powershell
cd client
flutter pub get
flutter analyze
flutter test
flutter build windows --release
```

## 打包

```powershell
powershell -ExecutionPolicy Bypass -File scripts\package-windows.ps1
```

脚本会生成 `dist\Atsume-<版本>` 发布目录、免安装 ZIP 和 NSIS 安装包。NSIS 默认找 `.cache\tools\nsis\Bin\makensis.exe`，也可以放在 `PATH` 里；只出免安装 ZIP 时加 `-SkipInstaller`。

打包脚本会把 Maven、pub、Gradle、NuGet 的缓存写到项目内的 `.cache\`，不会占用 C 盘用户目录。

## 目录约定

- `src/main/java/com/elaina/search/controller/` 只做参数接收和响应封装，业务逻辑放在 service 或 manager。
- `src/main/java/com/elaina/search/datasource/` 放内容源实现，新增来源优先复用现有 `DataSource` 抽象。
- `client/lib/features/` 按功能分目录，页面、状态和仓储放在同一个功能目录下。
- `client/lib/core/` 放跨功能的基础能力，例如后端进程管理、播放引擎、日志。
- `packages/media_kit_video/` 是 `media_kit_video 2.0.1` 的本地补丁副本，改动范围见 `ATSUME_PATCH.md`；升级时先确认上游是否已修复对应问题。
- `src/main/resources/scripts/` 是内置内容源脚本，需要遵守现有的脚本契约和沙箱限制。

## 提交信息

建议使用 [Conventional Commits](https://www.conventionalcommits.org/)：

```
feat(search): 增加按年份筛选
fix(player): 修复全屏切换后黑屏
refactor(datasource): 收拢分页参数解析
build: 调整安装包缓存目录
docs: 补充 libmpv 获取方式
```

scope 可省略，描述用中文或英文都可以。避免“修改”“更新一下”这类看不出内容的提交信息。

## Pull Request

- 一个 PR 只做一件事。功能、重构和格式化不要混在一起。
- 改动尽量控制在可审查的范围内。上千行的 PR 请先拆开。
- 修 Bug 请关联对应 Issue；新功能请先开 Issue 讨论方向，避免做完才发现不在计划里。
- PR 描述请自己写，AI 可以帮忙润色措辞。
- 新增依赖前先说明用途、体积和维护成本。
- 新增功能要有错误处理、边界处理和测试；修改公共逻辑时检查所有调用方。

审查者可能要求修改，也可能拒绝。常见原因是性能开销不可接受、引入安全或隐私问题、维护成本过高、方向与 Local-first 定位不符，或者已经有更简单的做法。拒绝针对的是改动本身。

## AI 辅助

不禁止使用 AI 写代码。用了就在 PR 模板里勾一下，简单说明用在哪，不需要披露模型，也不需要把 AI 生成的部分单独标出来。

要求只有一条：你要能解释改动的逻辑。审查者问起时，不能只会说“这是 AI 写的”。

## 数据源脚本

- 脚本只访问用户有权访问的站点；
- 不把 Cookie、Token 或账号信息写死在脚本里；
- 失败时给出可分类的错误，不要吞异常；
- 新增或修改脚本时说明目标站点、测试关键词和失败情况；
- 新增脚本必须走现有脚本契约，并通过静态检查和沙箱测试；
- 不提交绕过验证码、付费墙或访问控制的代码。

## 不要提交

- API Key、Cookie、账号凭据、浏览器 Profile；
- SQLite 数据库、日志、截图；
- `atsume-data/`、`dist/`、`build/`、`.cache/`；
- `vendor/` 下的 libmpv 二进制。

## 许可证

本项目基于 [GNU 通用公共许可证第 3 版（GPL-3.0）](./LICENSE) 授权。参与贡献即表示你同意你的代码以此许可证分发。
