# Atsume

Windows 上的本地优先内容聚合工具。把番剧、影视、小说、漫画和图库的搜索、播放、收藏放在一个入口里。

内容来自内容源脚本，直接访问第三方站点；需要人机验证时调用本机 Chrome 或 Edge。后端只监听本机回环地址，数据存成单个 SQLite 文件。

> `0.1.0-alpha`，还在公开测试前。第三方站点可能改版或失效，软件不保证源长期可用。

## 功能

- 发现页：放送表、本季热门、继续观看、影视更新、往季番剧。
- 搜索与详情：番剧、影视、小说、漫画，可按来源和类型筛选。
- 播放：HLS、本地媒体代理、弹幕、倍速、全屏、截图。
- 超分：番剧用 Anime4K，影视用 RTX VSR，条件不满足时自动回退。
- 收藏与记录：想看、在看、看过。
- 图库与下载目录。
- 脚本工坊：生成、静态检查、AI 审查、沙箱测试、修订和回滚。
- 人机验证：复用本机 Chrome 或 Edge，不打包 Chromium。

## 当前限制

- 小说、漫画没有内置阅读器，章节交给系统浏览器。
- AI 助手只有后端接口，客户端入口还没开放。
- 脚本工坊在 AI 生成和试跑阶段不注入已保存的登录凭据。
- 没有代码签名，Windows SmartScreen 可能提示未知发布者。
- `0.1.0-alpha` 实测：安装包约 155 MB，免安装 ZIP 约 180 MB，空闲内存约 460 MB。

## 下载与运行

安装包和免安装 ZIP 发布在 [Releases](https://github.com/kawaii-yileina/atsume/releases)。如果 Releases 里只有 `libmpv-0.42.0`，说明应用本体还没打包发布。

运行数据在 `%APPDATA%\Atsume`，覆盖安装或卸载重装不会丢。可以用 `ATSUME_DATA_DIR` 改到其他目录。设置页提供“复制诊断报告”和“打开日志目录”。

## 开发

客户端是 Flutter，后端是 Spring Boot + SQLite。构建需要 JDK 17、Maven 3.9+、Flutter 3.50+ 和 Visual Studio 2022 的 C++ 工作负载。

构建、打包、libmpv 获取和 PR 要求见 [CONTRIBUTING.md](./CONTRIBUTING.md)。

## 许可证

GPL-3.0，见 [LICENSE](./LICENSE)。随包组件与许可证说明见 [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md)。

## 参与

- 提交代码或脚本前请阅读 [CONTRIBUTING.md](./CONTRIBUTING.md)；
- 安全问题报告方式见 [SECURITY.md](./SECURITY.md)。

## 致谢

- [media-kit](https://github.com/media-kit/media-kit)：跨平台播放和 Flutter 纹理输出。
- [mpv](https://github.com/mpv-player/mpv) 与 [FFmpeg](https://ffmpeg.org/)：解码、渲染和媒体处理。
- [Anime4K](https://github.com/bloc97/Anime4K)：超分着色器。
- [Bangumi](https://bangumi.tv/)：番剧元数据。
- [弹弹play](https://www.dandanplay.com/) 与 [哔哩哔哩](https://www.bilibili.com/)：弹幕数据。
- [Kazumi](https://github.com/Predidit/Kazumi)：弹幕图标素材。
- [Flutter](https://flutter.dev/)、[Spring Boot](https://spring.io/projects/spring-boot) 与 [SQLite](https://sqlite.org/)：客户端、本地后端和数据存储。
- 感谢所有提交 Issue 和 PR 的人。
