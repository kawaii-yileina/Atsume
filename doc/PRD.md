# NexusSearch 聚合搜索中台 —— PRD（完整产品需求文档）

> 版本：v1.1 ｜ 状态：已评审定稿（v1.1 增补 R10 搜索历史、A4.2 搜索质量基建、A4.3 智能体前端完善）
> 前置文档：[需求文档](./需求文档.md) ｜ 本文档包含：完整功能需求、系统设计约束、接口与数据设计、**UI 设计规范**、里程碑
> 技术基线：Spring Boot 3.x + JDK 17 ｜ Vue 3 + Vite + Ant Design Vue 4.x ｜ MySQL 8 ｜ Elasticsearch 8.x ｜ Logstash ｜ Kibana

---

## 目录

1. [产品概述](#1-产品概述)
2. [用户画像与用户故事](#2-用户画像与用户故事)
3. [业务流程](#3-业务流程)
4. [功能需求详述](#4-功能需求详述)
5. [后端架构与设计模式规范](#5-后端架构与设计模式规范)
6. [数据模型设计](#6-数据模型设计)
7. [接口设计](#7-接口设计)
8. [非功能需求](#8-非功能需求)
9. [UI 设计规范（前端设计要点）](#9-ui-设计规范前端设计要点)
10. [页面级设计说明](#10-页面级设计说明)
11. [里程碑与验收](#11-里程碑与验收)
12. [风险与预案](#12-风险与预案)

---

## 1. 产品概述

### 1.1 一句话定位

> **NexusSearch：一次输入，聚合搜索帖子、用户、图片与全网搜索结果；对企业，则是一个"接入即搜索"的通用搜索中台。**

### 1.2 产品目标

| 目标类型 | 描述 |
| --- | --- |
| 用户价值 | 消除多平台切换，单页聚合四类检索结果 |
| 企业价值 | 新数据源接入只需实现一个适配器并注册，无需改动搜索主链路 |
| 技术价值 | 完整实践设计模式（适配器/注册器/门面）、ES 实战、3 种数据同步、爬虫、并发编程、压测 |

### 1.3 名词解释

| 名词 | 定义 |
| --- | --- |
| 聚合搜索 | 一次请求并发查询多个数据源，分区合并展示 |
| 数据源（DataSource） | 一类可被搜索的内容提供方（帖子/用户/图片/网页结果…） |
| 搜索中台 | 将搜索能力抽象为可复用、可插拔的平台层 |
| 数据同步 | 将 MySQL 中的业务数据同步到 ES 以支持全文检索的过程 |

---

## 2. 用户画像与用户故事

### 2.1 用户画像

- **小北（访客）**：程序员，想同时查"某个技术关键词"的教程文章、相关作者、配图和更多网页结果，不想开四个网站。
- **小南（注册用户）**：每天查资料，希望收藏好文章、点赞支持作者、回看自己的搜索历史。
- **小泽（创作者）**：在平台发技术帖，希望自己的帖子能被搜到并获得点赞收藏。
- **管理员小北妈**：负责内容审核，需要下架违规帖、封禁账号、查看接入的数据源。

### 2.2 用户故事（User Story）

| 编号 | 用户故事 | 验收要点 |
| --- | --- | --- |
| US-01 | 作为访客，我在首页输入关键词回车后，希望页面按"网页结果 / 帖子 / 用户 / 图片"分区展示所有来源的结果 | 四类结果并发返回；任一来源失败不影响其他来源展示 |
| US-02 | 作为访客，我点击"图片"Tab 后，希望能翻页浏览更多图片 | 图片 Tab 分页加载，点图可跳原图 |
| US-03 | 作为访客，我点击"网页"Tab 后，希望看到来自 Bing/百度/搜狗 的自然搜索结果卡片 | 每条结果含标题、摘要、来源标识、可点击跳转 |
| US-04 | 作为注册用户，我点击帖子结果卡片可进入详情页，并进行点赞/收藏 | 点赞/收藏状态实时刷新，未登录引导登录 |
| US-05 | 作为注册用户，我能发布帖子（标题+内容+标签），发布后 1 分钟内可被 ES 搜索到 | 双写/增量同步保证近实时 |
| US-06 | 作为用户，我可以用 GitHub 一键登录 | OAuth 授权成功后建立本地会话并自动建号 |
| US-07 | 作为管理员，我能在后台对帖子做增删改查、对用户封禁 | 权限校验失败返回 40300 无权限 |
| US-08 | 作为用户，我在搜索页切换 Tab / 翻页后刷新浏览器，页面状态不丢失 | 查询条件写入 URL，刷新后还原 |

---

## 3. 业务流程

### 3.1 聚合搜索主流程

```mermaid
flowchart TD
    A[用户输入关键词回车] --> B[前端写入 URL 状态<br/>触发 searchAll 接口]
    B --> C{后端 SearchFacade 门面}
    C --> D[CompletableFuture 并发调用 4 个数据源]
    D --> D1[WebSearchDataSource<br/>爬 Bing/百度/搜狗]
    D --> D2[PostDataSource<br/>ES 搜索帖子]
    D --> D3[UserDataSource<br/>MySQL 搜用户]
    D --> D4[PictureDataSource<br/>jsoup 爬必应图片]
    D1 & D2 & D3 & D4 --> E[allOf.join 聚合 SearchVO]
    E --> F[前端分区渲染结果]
    F --> G[用户切 Tab<br/>前端仅本地切换分区<br/>翻页才再发分类请求]
```

### 3.2 数据同步流程（三种方式并行存在）

```mermaid
flowchart LR
    subgraph 方式一 双写
    A1[发帖/更新帖] --> A2[写 MySQL] --> A3[同步写 ES]
    end
    subgraph 方式二 定时同步
    B1[定时任务每分钟] --> B2[查近5分钟变更<br/>含逻辑删除] --> B3[分批 bulk 写 ES]
    end
    subgraph 方式三 Logstash
    C1[(MySQL binlog/查询)] --> C2[Logstash JDBC 管道] --> C3[定时批量写 ES]
    end
    A3 & B3 & C3 --> D[(Elasticsearch)] --> E[Kibana 看板]
```

### 3.3 GitHub OAuth 登录流程

```mermaid
sequenceDiagram
    participant U as 用户
    participant F as 前端
    participant B as 后端
    participant G as GitHub
    U->>F: 点击 GitHub 登录
    F->>G: 跳转 authorize?client_id
    G-->>F: redirect?code=xxx
    F->>B: GET /user/login/callback?code
    B->>G: POST access_token(code)
    G-->>B: access_token
    B->>G: GET /user 拉取资料
    B->>B: 查/建本地账号，写 Session
    B-->>F: 重定向回前端（携带登录态）
```

---

## 4. 功能需求详述

> 优先级：P0 = 首版必须；P1 = 增强。所有接口统一返回体 `{code, data, message}`。

### 4.1 用户模块（P0）

| 功能 | 描述 | 校验/规则 |
| --- | --- | --- |
| 账号注册 | 账号 + 密码注册 | 账号 ≥ 4 位；密码 ≥ 8 位须含字母数字；账号唯一 |
| 账号登录 | 账号密码登录，Session 会话 | 错误提示模糊化（账号或密码错误） |
| GitHub OAuth | 跳转授权 → 回调建号/登录 | client_id/secret 走配置；回调需绑定本地会话 |
| 用户注销 | 退出登录，销毁 Session | — |
| 权限体系 | `user` / `admin` 两角色 | 基于 AOP `@AuthCheck` 注解校验，未登录 40100，无权限 40300 |
| 个人主页 | 展示昵称、头像、简介、TA 的帖子、我的收藏 | — |

### 4.2 聚合搜索模块（P0，核心）

| 功能 | 描述 | 规则 |
| --- | --- | --- |
| 一框聚合搜索 | 首页单搜索框，回车触发 `POST /search/all` | 并发查询四类数据源；单源异常降级为空集合并告警日志 |
| 分类深度搜索 | Tab 切换"网页/帖子/用户/图片"，各自独立分页 | 首屏聚合结果直接复用；翻页/换词才发分类接口 |
| URL 状态同步 | `?type=post&q=java&page=2` | 刷新/前进后退/复制链接均可还原结果 |
| 敏感词过滤 | 搜索词与发帖内容过敏感词库（DFA/AC 自动机） | 命中则拒绝或脱敏 |
| 搜索历史/热词（P1，已交付） | 登录用户记录历史；匿名用户记录浏览器本地历史；首页展示热词榜；搜索结果页右栏展示相关搜索/最近搜索/热搜 | 登录用户历史存 MySQL（每用户最多保留 100 条，按"用户+关键词"去重）；匿名历史存 localStorage；热词按 30 天窗口统计并缓存 10 分钟；历史可单条删除与一键清空 |
| 搜索质量（A4.2，已交付） | 跨引擎/跨脚本按 URL 归一化去重；死链过滤（仅丢弃 404/410）；脚本源连续失败按健康分降级并冷却重试 | 去重与死链数量、降级来源通过 `quality` 字段返回；死链探测只发 HEAD、不跟随重定向、仅探测 80/443、整页 500ms 预算 |
| 智能体前端完善（A4.3，已交付） | AI 回答 Markdown 渲染、一键复制、停止生成、失败重试、空会话推荐提问 | Markdown 经 DOMPurify 白名单消毒（不含 img/iframe/script）；停止后保留已生成内容；切换会话自动中断在途流 |

### 4.3 网页结果聚合模块（P0，本项目特色）

| 功能 | 描述 | 规则 |
| --- | --- | --- |
| 多引擎结果聚合 | 抓取 Bing、百度、搜狗的自然结果 | 每个引擎实现为独立 `DataSource`；首页聚合各取前 10 条 |
| 结果卡片统一化 | 标题 / 摘要 / 来源引擎标识 / 链接 | 不同引擎字段映射到统一 `WebResult` 模型 |
| 引擎降级 | 某引擎超时(≥3s)或被反爬 | 静默降级，前端无感知；日志告警 |
| 官方 API 扩展位 | `WebSearchDataSource` 预留 `engine=api` 策略 | 通过配置切换爬虫/API 策略，不改动主链路 |
| 合规要求 | 仅抓自然结果、携带 UA、控制频率 | 不绕过登录/验证码；robots 友好；QPS 限流 |

### 4.4 帖子模块（P0）

| 功能 | 描述 | 规则 |
| --- | --- | --- |
| 帖子列表 | 分页、可按标签/搜索词过滤 | 列表走 ES |
| 帖子详情 | 标题、内容(MD 渲染)、作者卡、互动区 | 浏览数 +1 |
| 发布/编辑/删除（登录） | 标题 ≤ 80 字、内容 ≤ 8192 字、标签 ≤ 5 个 | 删除为逻辑删除 |
| 点赞/取消点赞 | 每用户每帖仅一次 | 数据库唯一约束兜底 |
| 收藏/取消收藏 | 收藏夹 = 我的收藏列表 | 同上 |

### 4.5 用户搜索模块（P0）

- 按昵称模糊搜索（`userName`），返回脱敏 `UserVO`（脱敏手机号/邮箱）。
- 管理员可查全量并使用完整查询条件（`my` 参数标记仅本人）。

### 4.6 图片搜索模块（P0）

- jsoup 爬取必应图片搜索结果（解析 `m` 属性中 `murl` 与标题）。
- 瀑布流/网格展示，点击新窗口打开原图；分页参数映射为必应 `first` 偏移。

### 4.7 管理后台（P0）

| 功能 | 权限 |
| --- | --- |
| 帖子管理：全条件分页查询、新增、修改、删除（含批量删除） | admin |
| 用户管理：分页查询、创建、修改、删除、封禁 | admin |
| 数据源管理：查看已注册数据源清单与状态、手动触发全量同步 | admin |
| 数据看板（P1）：Kibana iframe 或指标摘要 | admin |

### 4.8 数据同步模块（P0）

| 方式 | 实现要点 | 适用场景 |
| --- | --- | --- |
| 双写 | 发帖/更新/删除时同事务后写 ES（`PostEsDTO`）；失败不影响主流程，记日志补偿 | 近实时（毫秒级延迟） |
| 定时增量 | `@Scheduled(fixedRate=60s)` 查近 5 分钟变更（含已删除），分批 500 条 bulk 写 ES | 兜底补偿，解决双写丢失 |
| Logstash | JDBC input 定时拉取 `updateTime > last_run` 的记录写 ES；提供 `logstash.conf` | 零代码同步；对比三种方案优缺点形成文档 |

- 启动一次性任务：全量同步 MySQL → ES（`job/once`），用于初始化或重建索引。
- 同步策略可配置开关（`application.yml`），便于演示不同方案。

### 4.9 AI 智能体搜索模块（P1，A1 已交付）

- **会话式搜索**（`/agent`）：自然语言提问 → AI 自主规划并调用受限工具（`listCapabilities` 能力自描述 / `executeSearchPlan` 类型白名单+敏感词+限流搜索）→ SSE 流式回答，结果以结构化卡片（复用各源卡片组件）直出对话流。
- **工具安全边界**：AI 无法触达白名单之外的任何能力；关键词强制 DFA 脱敏；单会话工具轮次受限。
- **会话持久化**：会话与消息（含结果块 JSON）落库，刷新/重进完整还原；会话可管理（新增/删除）。
- **降级策略**：AI 未启用/调用失败时降级为普通聚合搜索结果并明示。

### 4.10 脚本化多源与图集模块（P1，A2 已交付）

| 项 | 说明 |
| --- | --- |
| 沙箱引擎 | GraalJS：禁 Java 互操作/文件/进程；语句数 + 超时双重熔断；每次执行独立上下文 |
| 脚本契约 | 头部 `/* nexus-script {...} */` 元数据（name/searchType/displayName/requiresAuth/allowedHosts/filters）+ `search(keyword, page, opts)`；HTTP 经 `JSON.parse(http.get(url))`（JSON 字符串契约，无跨语言映射歧义） |
| 分页契约 | `search` 可返回 `total`/`totalPages`/`hasNext`；`http.get` 响应含 `headers`（小写键，可读 `x-wp-total` 等源站分页头）；后端把每脚本预算经 `opts.filters.pageSize` 注入，脚本应遵守 |
| 详情契约（album 可选） | 脚本可实现 `detail(url)` 返回 `{ title?, cover?, items:[{type,url}] }`；未实现则后端回退 WordPress / 通用 HTML |
| 内置源 | `yandere.js`（moebooru JSON API）、`pixiv.js`（官方 ajax，Cookie 可选）、`cosplaytele.js`（WordPress 官方接口，含 `detail`） |
| 网络安全 | 域名白名单（SSRF 防护）+ http 强制升级 https + 不跟随重定向 + 出站代理可选（被墙源） |
| 新源扩展 | 新增 js 文件即被注册表装载、聚合搜索/红点订阅/AI 能力清单自动感知（OCP） |
| 图集浏览 | 图集专栏卡片 → 详情页按**上传顺序**浏览整组媒体：视频（iframe）在前、图片懒加载带序号；**三级解析链**：脚本 `detail(url)` → WordPress 官方接口（slug 去 `.html`/`.php` 后缀）→ 通用 HTML 解析（懒加载兼容 + 占位/图标过滤），新增策略零改主流程 |
| 分页 | 脚本源可回传真实总数（`total`/`totalPages`），分页器显示准确页数；拿不到时回退"渐进式总数"（当前页之前确切数 + 当前页 + 有下一页预支一页）。**多脚本合并采用轮转交叉 + 按源均分预算**，保证每个源都能进入本页 |
| 结果页筛选 | 分类态新增筛选条：**搜索源多选**（服务端筛选，只跑选中脚本、总数同步收敛）+ **标题多关键字**（前端 AND，当前页）；筛选条件写入 URL（`sources`/`title`）可还原 |

### 4.11 订阅更新流模块（P1，A2.4 已交付）

- 关键词 + 数据源订阅（上限 20/人，唯一索引幂等）；可订阅类型：album/illustration/picture/web。
- 后台巡检：每 10 分钟处理到期订阅（单订阅节奏 **3 小时**，用户决策）；拉最新一页与快照 diff，新增计入红点（上限 99）。
- 红点呈现：个人中心订阅 Tab 徽标 + 导航栏"个人中心"全局红点（前端 60s 轮询未读数）。
- 交互：立即检查（手动触发 diff）、点击订阅直达搜索页并清红点、取消订阅。
- 凭据安全：用户可选提供的站点凭据（如 Pixiv Cookie）仅存于单次请求内存，不落库不进日志；拒绝提供时自动换源。

---

## 5. 后端架构与设计模式规范

> 本项目代码结构模仿 yuso 并按 Spring Boot 3 重写，包名改为 `com.nexus.search`（示例）。

### 5.1 分层架构

```
controller      接口层（参数校验、封装返回）
service         业务层（业务逻辑、ES 查询）
mapper/esdao    数据层（MyBatis-Plus + ES DAO）
datasource      数据源层（★设计模式核心★）
manager         通用管理层（搜索门面、搜索结果后处理、限流/敏感词等）
quality         搜索质量层（结果清洗 SPI、死链探测、源健康分）
job             定时任务（once 全量 / cycle 增量）
aop/annotation  切面与注解（权限校验、鉴权）
common          通用返回、错误码、常量
config          配置类（ES、COS、Session、MyBatis-Plus、线程池…）
model           dto / vo / entity / enums
wxmp→github     （原微信模块替换为 GitHub OAuth 模块）
```

### 5.2 设计模式落地清单（必须全部体现）

| 模式 | 落地位置 | 解决的问题 | 规范要求 |
| --- | --- | --- | --- |
| **适配器模式（Adapter）** | `PostDataSource`、`UserDataSource` 等实现统一 `DataSource<T>` 接口，内部适配 `PostService`/`UserService` 的异构查询 | 各业务服务方法签名不一致，无法被统一搜索 | 所有数据源必须实现 `DataSource<T>#doSearch(searchText, pageNum, pageSize)`，禁止在门面中出现 if-else 判断具体类型 |
| **注册器模式（Registry）** | `DataSourceRegistry` 维护 `Map<SearchTypeEnum, DataSource>`，`@PostConstruct` 时把 Spring 容器中所有数据源注册进来 | 新增数据源无需修改门面与控制器 | 注册器提供 `getDataSourceByType(type)`；**推荐用"注入 `List<DataSource>` + 按 `getType()` 自动注册"的方式实现，新增数据源零改动接入（这是超越原版的扩展点）** |
| **门面模式（Facade）** | `SearchFacade#searchAll` 统一聚合入口 | 前端只需一个接口一个参数即可搜全部 | 门面内用 `CompletableFuture.supplyAsync` 并发查询；使用自定义线程池（配置类暴露），`allOf().join()` 聚合；异常单源捕获降级 |
| 策略模式（Strategy，辅助） | 网页结果聚合的"引擎策略"：`BingStrategy` / `BaiduStrategy` / `SogouStrategy` / 预留 `ApiStrategy` | 多引擎解析逻辑可插拔、可配置 | 每个 strategy 负责构造请求 + 解析为统一 `WebResult` |
| 模板方法（Template Method，辅助） | 爬虫策略基类 `AbstractWebEngineStrategy`：定义"构建 URL → 请求 → 解析 → 截断"骨架，子类只实现差异步骤 | 减少三个引擎爬虫重复代码 | 请求超时、UA、重试统一在模板中处理 |
| 单例模式（Singleton） | Spring Bean 默认单例；注册器/门面/线程池均为单例 | — | 用 Spring 容器管理，不手写 DCL |
| 建造者模式（Builder） | ES 查询条件构建（`QueryBuilder` 链式）、响应 VO 组装 | 多条件查询代码可读性 | 使用 Lombok `@Builder` 或 ES 客户端原生 Builder |

### 5.3 核心类图

```mermaid
classDiagram
    class DataSource~T~ {
        <<interface>>
        +doSearch(searchText, pageNum, pageSize) Page~T~
    }
    class PostDataSource {
        -PostService postService
        +doSearch() Page~PostVO~
    }
    class UserDataSource {
        -UserService userService
        +doSearch() Page~UserVO~
    }
    class PictureDataSource {
        +doSearch() Page~Picture~
    }
    class WebSearchDataSource {
        -WebEngineRegistry registry
        +doSearch() Page~WebResult~
    }
    class DataSourceRegistry {
        -Map~String, DataSource~ map
        +getDataSourceByType(type) DataSource
    }
    class SearchFacade {
        +searchAll(SearchRequest) SearchVO
    }
    DataSource <|.. PostDataSource
    DataSource <|.. UserDataSource
    DataSource <|.. PictureDataSource
    DataSource <|.. WebSearchDataSource
    DataSourceRegistry o-- DataSource
    SearchFacade --> DataSourceRegistry : 分类搜索
    SearchFacade --> DataSource : 并发聚合
```

### 5.4 优化演进要求（写简历亮点用）

1. 原始版本：Controller 中 if-else 按类型串行查询（作为"重构前"对照保留在文档/分支中）；
2. 优化一：门面 + 注册器 + 适配器消除 if-else；
3. 优化二：`CompletableFuture` 并发查询，聚合接口 RT ≈ 最慢单源而非总和；
4. 优化三：JMeter 压测对比优化前后 QPS/P95，形成报告。

---

## 6. 数据模型设计

### 6.1 MySQL 表

```sql
-- 用户表
user(id, user_account UNIQUE, user_password, user_name, user_avatar,
     user_profile, user_role['user','admin'], create_time, update_time,
     is_delete, unionid /* GitHub openid */)

-- 帖子表
post(id, title, content, tags /* json 数组字符串 */, user_id,
     thumb_count, favour_count, create_time, update_time, is_delete)

-- 帖子点赞表
post_thumb(id, post_id, user_id, create_time, update_time,
     UNIQUE(post_id, user_id))

-- 帖子收藏表
post_favour(id, post_id, user_id, create_time, update_time,
     UNIQUE(post_id, user_id))
```

- 所有表含 `create_time/update_time/is_delete` 三字段；逻辑删除。
- 帖子点赞数/收藏数冗余存储在 post 表，保证列表性能。

### 6.2 ES 索引

```json
// post 索引：post_info（ik_max_word 分词）
{
  "id": "long",
  "title":   { "type": "text", "analyzer": "ik_max_word", "search_analyzer": "ik_smart" },
  "content": { "type": "text", "analyzer": "ik_max_word", "search_analyzer": "ik_smart" },
  "tags":    { "type": "keyword" },
  "userId": "long",
  "thumbCount": "long",
  "favourCount": "long",
  "createTime": "date",
  "updateTime": "date",
  "isDelete": "integer"
}
```

- 图片、网页结果**不建索引**：实时爬取，无落库需求。
- 提供 `sql/` 目录：建表语句 + 索引创建脚本 + 初始数据。

---

## 7. 接口设计

### 7.1 接口总览

| 模块 | 接口 | 方法 | 权限 |
| --- | --- | --- | --- |
| 搜索 | `/search/all` | POST | 公开 |
| 搜索 | `/search/type` | POST | 公开 |
| 用户 | `/user/register` `/user/login` `/user/logout` `/user/current` | POST/GET | 公开/登录 |
| 用户 | `/user/github/login/callback` | GET | 公开 |
| 用户 | `/user/search` `/user/list/page` `/user/add|update|delete` | POST | 公开/admin |
| 帖子 | `/post/add|delete|update|list/page/vo|my/list/page/vo` | POST | 视接口 |
| 帖子 | `/post/search/page/vo`（走 ES） | POST | 公开 |
| 点赞 | `/post/thumb/`（do/undo） | POST | 登录 |
| 收藏 | `/post/favour/`（do/undo、my/list） | POST | 登录 |
| 图片 | `/picture/search/page` | GET | 公开 |
| 网页 | `/web/search/page` | GET | 公开 |
| 数据源 | `/datasource/list` `/datasource/full/sync` | GET/POST | admin |
| AI 助手 | `/agent/chat/stream`（SSE） `/agent/chat` `/agent/sessions` `/agent/session/{key}/messages` `/agent/session/{key}` | POST/GET/DELETE | 登录 |
| 跨源收藏 | `/favorite/add` `/favorite/{id}` `/favorite/my/list` | POST/DELETE/GET | 登录 |
| 图集 | `/gallery/detail?url=` | GET | 公开（限流） |
| 搜索源筛选 | `/search/sources?type=`（列出该类型可选脚本源） | GET | 公开（登录可见私有源） |
| 搜索历史 | `/search/history` `/search/history/{id}` | GET/DELETE | 登录（仅本人） |
| 热词/相关搜索 | `/search/hot` `/search/suggest?q=` | GET | 公开（按 IP 限流 5 QPS） |
| 订阅 | `/subscription/add` `/subscription/my/list` `/subscription/{id}/read` `/subscription/{id}/check` `/subscription/{id}` `/subscription/unread-count` | POST/GET/DELETE | 登录 |
| 脚本 | `/script/reload` `/script/list` | POST/GET | admin |

### 7.2 关键接口定义

```yaml
POST /search/all        # 聚合搜索
request:  { "searchText": "java", "type": "", "current": 1, "pageSize": 10 }
response: { "code": 0, "data": {
    "webList":     [ { "title": "...", "snippet": "...", "url": "...", "source": "bing" } ],
    "postList":    [ PostVO ],
    "userList":    [ UserVO ],
    "pictureList": [ { "title": "...", "url": "..." } ]
}}

POST /search/type       # 分类搜索（含网页 Tab 分页 + 脚本源筛选）
request:  { "searchText": "java", "type": "post|user|picture|web|illustration|album", "current": 1, "pageSize": 10,
            "sources": ["yandere", "pixiv"] }   # sources 仅对脚本源生效；为空不筛选
response: { "code": 0, "data": { "dataList": [...], "total": 100, "quality": { ... } } }

GET /search/sources?type=illustration   # 列出该类型可选来源（搜索源筛选用）
response: { "code": 0, "data": [ { "name": "yandere", "displayName": "Yande.re 插画" } ] }

GET /search/history?limit=10            # 我的搜索历史（需登录）
response: { "code": 0, "data": [ { "id": 1, "keyword": "java", "createTime": "...", "updateTime": "..." } ] }

GET /search/hot?limit=8                 # 全站热搜词
response: { "code": 0, "data": [ { "keyword": "java", "count": 12 } ] }

GET /search/suggest?q=ja&limit=6        # 相关搜索（登录用户匹配本人历史；匿名用户从公开热词筛选）
response: { "code": 0, "data": [ { "keyword": "java 事务", "count": 2 } ] }
```

**`quality` 字段约定（A4.2）**：`duplicateRemoved` 本次去重条数，`deadLinkRemoved` 本次过滤的失效/非法链接条数，`degradedSources` 处于降级状态的脚本源（含 `type/name/displayName/score/status/failureCount`，`status` 为 `DEGRADED` 或 `UNAVAILABLE`）。

- 统一返回体：`code=0` 成功；`4xxxx` 业务错误；`5xxxx` 系统错误。
- 分页参数校验：`current ≥ 1`，`pageSize ≤ 20`（网页/图片源强制上游限制）。

---

## 8. 非功能需求

| 类别 | 要求 |
| --- | --- |
| 性能 | 聚合搜索 P95 ≤ 1.5s；分类搜索（ES）P95 ≤ 500ms；爬虫源超时 3s 即降级 |
| 并发 | 自定义线程池（核心 8 / 最大 16 / 队列有界），隔离爬虫与 ES 查询 |
| 可用性 | 单源失败不影响聚合结果；定时同步兜底双写丢失 |
| 安全 | Session 鉴权；密码 BCrypt/加盐加密；GitHub secret 不入库不入库配置文件明文（用环境变量）；防 SQL 注入（MP 参数化）；敏感词过滤；接口限流（爬虫源 1 QPS/用户） |
| 兼容 | Chrome/Edge/Safari 最新两个大版本；移动端 ≤768px 响应式可用 |
| 可观测 | 请求日志 AOP；同步任务执行日志；Kibana 看板（搜索量/慢查询） |
| 部署 | 提供 Dockerfile 与 docker-compose（MySQL + ES + Kibana + Logstash + 后端 + 前端 Nginx）；README 一键启动说明 |

---

## 9. UI 设计规范（前端设计要点）

> 设计理念：**"Nexus（连接）"** —— 渐变光晕象征多数据源在此汇聚。整体为**现代渐变科技风**：深色导航承载品牌感，浅色内容区保证长列表可读性，蓝紫渐变贯穿所有关键操作与强调元素，全站气质统一。

### 9.1 设计原则

1. **搜索即页面**：任何页面搜索框都在视觉焦点位，聚合搜索首页是"大搜索框舞台页"；
2. **来源可辨**：每类结果有专属色与图标，用户一眼区分数据来源；
3. **克制装饰**：渐变只用于主按钮、Logo、选中态、强调数字，内容区大量留白；
4. **状态完整**：每个列表必须有 加载骨架屏 / 空状态 / 错误重试 三态设计。

### 9.2 色彩系统（Design Tokens）

| Token | 值 | 用途 |
| --- | --- | --- |
| `--nx-primary` | `#4F6BFF`（品牌蓝） | 主按钮、链接、选中态 |
| `--nx-gradient` | `linear-gradient(135deg, #4F6BFF 0%, #8A5CFF 55%, #C34DFF 100%)` | Logo、主按钮、聚焦光晕、进度条 |
| `--nx-bg-page` | `#F7F8FC` | 内容区页面底色 |
| `--nx-bg-dark` | `#0E1230` | 顶部导航 / Footer / 首页舞台背景 |
| `--nx-surface` | `#FFFFFF` | 卡片 |
| `--nx-text-1/2/3` | `#1C2044 / #5A607F / #9AA0BC` | 一/二/三级文本 |
| 来源色-网页 | `#00B782`（绿） | 网页结果 Tag |
| 来源色-帖子 | `#4F6BFF`（蓝） | 帖子 Tag |
| 来源色-用户 | `#FF8A3D`（橙） | 用户 Tag |
| 来源色-图片 | `#C34DFF`（紫） | 图片 Tag |
| 语义色 | 成功 `#23B862` 警告 `#FFB020` 错误 `#F25555` | 反馈 |

> 规则：同一页面渐变元素 ≤ 2 处；来源色仅用于 Tag/图标/左侧描边，不做大面积填充。

### 9.3 字体与字号

- 字体族：`Inter, "PingFang SC", "Microsoft YaHei", sans-serif`；代码 `JetBrains Mono`。
- 字阶：H1 28/36 semibold（首页标题）、H2 20/28（分区标题）、正文 14/22、辅助 12/20；
- 搜索词高亮：`<em>` 用 `--nx-primary` 加粗，不换底色。

### 9.4 布局与栅格

- 内容区最大宽 **1200px** 居中，12 栅格，间距 8 的倍数（8/16/24）；
- 导航高度 64px 固定吸顶；内容区上下留白 ≥ 24px；
- 搜索页布局：左侧 8 栏结果列表 + 右侧 4 栏信息板（热词/数据源状态）；
- 移动端（≤768px）：单列，Tab 改为横向滚动，搜索框吸顶。

### 9.5 组件规范

| 组件 | 规范 |
| --- | --- |
| 聚合搜索框 | 高 48px，圆角 24（胶囊型），右侧渐变搜索按钮；聚焦时外圈 3px 渐变光晕 `box-shadow: 0 0 0 3px rgba(79,107,255,.15)`；内嵌清空按钮 |
| 结果卡片 | 圆角 12，白底，默认无边框仅 hover 阴影 `0 6px 24px rgba(28,32,68,.08)`；左侧 3px 来源色描边；标题 16 semibold，摘要两行截断 |
| 来源 Tag | 胶囊 24px 高，来源色 10% 底 + 来源色文字 + 图标（🌐网页 📝帖子 👤用户 🖼图片） |
| Tab 切换 | 下划线滑动动画，选中文字 `--nx-primary` + 2px 渐变下划线；带结果数量徽标 |
| 图片网格 | CSS Grid 4 列（移动 2 列），等比裁剪圆角 8，hover 显示标题遮罩 |
| 骨架屏 | Ant Design `Skeleton`，卡片高度与真实卡片一致，禁止布局跳动（CLS≈0） |
| 空状态 | 插画 + "换个关键词试试"，并给出热词快捷入口 |
| 错误态 | "该来源暂时不可用，已为你展示其他来源" + 重试按钮 |
| 按钮 | Primary 渐变底白字圆角 8；hover 提亮 5%；次级按钮白底 1px 边框 |
| 暗色导航 | 深底 `--nx-bg-dark`，白字，选中项渐变下划线；移动端折叠为抽屉 |

### 9.6 动效

- 结果区进入：卡片 120ms 交错淡入上移（≤ 16px），单卡片 ≤ 240ms；
- Tab 切换：内容区 150ms 淡入，不做大位移；
- 全站遵循 `prefers-reduced-motion`。

---

## 10. 页面级设计说明

### 10.1 页面清单（Vue Router）

| 路由 | 页面 | 布局 |
| --- | --- | --- |
| `/` | 聚合搜索首页（舞台页） | DarkHero 布局 |
| `/search` | 搜索结果页（聚合 + Tab 分类共用；含插画/图集脚本源 Tab） | 经典两栏布局 |
| `/post/:id` | 帖子详情 | 单栏 720px |
| `/post/write` | 发布/编辑帖子 | 单栏 800px |
| `/user/:id` | 用户主页 | Profile 头图布局 |
| `/my` | 个人中心（我的帖子/收藏/跨源收藏夹/订阅红点） | 左菜单右内容 |
| `/agent` | AI 智能体对话（会话侧栏 + 流式对话 + 结果卡片直出） | 左侧栏 + 对话流 |
| `/gallery` | 图集浏览页（按上传顺序：视频在前、图片带序号懒加载） | 单栏媒体流 |
| `/admin/post` `/admin/user` `/admin/datasource` | 管理后台 | Pro 表格布局 |
| `/login` `/register` | 登录注册 | 居中卡片布局 |

### 10.2 聚合搜索首页（核心页面）

```
┌──────────────────────────────────────────────┐
│ ███ 深色 Hero 区（--nx-bg-dark + 渐变光晕装饰）│
│        N e x u s S e a r c h   Logo          │
│      "一次输入，连接全部信息源"  副标语          │
│   ┌────────────────────────────┐ ┌────┐      │
│   │  🔍 聚合搜索框（胶囊+光晕）   │ │搜索│      │
│   └────────────────────────────┘ └────┘      │
│      热词胶囊: ES   SpringBoot   爬虫 ...      │
│                                              │
│   数据源状态胶囊: 🌐3引擎 ● 📝ES ● 👤DB ● 🖼爬虫 │
├──────────────────────────────────────────────┤
│ 浅色区：特性介绍三卡片（聚合搜索/搜索中台/极速） │
└──────────────────────────────────────────────┘
```

- 交互：输入后回车 → 跳转 `/search?q=...`；
- Hero 区用径向渐变光斑（蓝/紫，透明度 ≤ 12%）做背景装饰，不使用噪点图。

### 10.3 搜索结果页

```
┌─ 导航（深色吸顶，内嵌缩小版搜索框）────────────┐
├──────────────────────────────────────────────┤
│ [全部] [🌐网页] [📝帖子] [👤用户] [🖼图片]  ← Tab│
├──────────────────────────┬───────────────────┤
│ 全部态：分区标题 + 前N条   │  右栏信息板        │
│  🌐 网页结果 (10)         │  · 相关搜索词      │
│    [卡片][卡片] 查看更多→  │  · 数据源健康状态   │
│  📝 帖子 (10) 查看更多→    │  · 搜索历史        │
│  👤 用户 (6)  查看更多→    │                   │
│  🖼 图片网格 (8) 查看更多→ │                   │
│ 分类态：该类结果分页列表    │                   │
│   + 底部分页器            │                   │
└──────────────────────────┴───────────────────┘
```

- 状态同步：Tab/关键词/页码/筛选条件（`sources`/`title`）全部写入 URL query；`onMounted` 从 URL 还原；
- "查看更多"点击即切 Tab（本地切换，无请求）；翻页才发 `/search/type`；
- 分类态筛选条：搜索源多选（`GET /search/sources?type=` 取可选源，服务端筛选）+ 标题多关键字（前端 AND，仅当前页），显示"筛选后 N 条"并可一键重置。

### 10.4 帖子详情页

- 面包屑 → 标题 → 作者卡（头像/昵称/时间）→ Markdown 正文 → 互动条（点赞 ❤️ ｜ 收藏 ⭐）；
- 点赞按钮点击后数字 +1 并播放 300ms 缩放动效；未登录弹出登录引导。

### 10.5 管理后台

- 复用 AntD Pro 表格模式：顶部筛选区 + 操作按钮区 + 表格 + 分页；
- 数据源管理页：卡片列表展示已注册数据源（名称/类型/状态/健康度）+ "全量同步"按钮（带二次确认与进度反馈）。

---

## 11. 里程碑与验收

| 阶段 | 内容 | 验收标准 |
| --- | --- | --- |
| M1 基础设施 | 脚手架、MySQL/ES/Kibana/Logstash 环境、统一返回/异常/权限切面、数据库与索引脚本 | 项目可启动；`/user/register` 跑通 |
| M2 用户与帖子 | 注册登录、GitHub OAuth、帖子 CRUD、点赞收藏 | 主流程全部走通 |
| M3 数据同步 | 双写、定时增量、Logstash、全量初始化任务 | 三种方式均可演示并出对比文档 |
| M4 搜索中台 | DataSource 体系（适配器/注册器/门面）、并发聚合、网页引擎聚合 | 新增一个演示数据源 ≤ 1 类代码可被搜到 |
| M5 前端 | 首页/结果页/详情/个人中心/后台全部页面 + UI 规范落地 + URL 状态同步 | 与本 PRD 9/10 章规范一致 |
| M6 调优交付 | 压测对比报告、docker-compose、README、Kibana 看板 | 一键启动演示成功 |
| A1 AI 智能体与跨源收藏（已完成） | /agent 会话式 AI 搜索（SSE 流式 + 受限工具 + 会话持久化）+ 跨源收藏夹 + 收藏集成 AI 卡片 | 用户实测通过：流式回答/结果卡片/收藏/刷新还原 |
| A2 脚本化多源与订阅（已完成） | GraalJS 沙箱多源（yandere/pixiv/cosplaytele）+ 图集浏览页 + 订阅更新流（3h diff 红点）+ 渐进式分页 + A2.5 AI 自诊断（listScriptSources/diagnoseSource）与脚本热重载（/script/reload） | 三源真实数据可搜可翻页、图集可顺序浏览、订阅红点闭环、AI 可诊断源故障——均已实测通过 |
| A2.6 详情/分页/筛选增强（已完成） | 图集详情三级解析链（脚本 `detail` / WordPress / 通用 HTML，含 slug 去后缀与 SSRF+白名单）；脚本分页元信息（`total`/`totalPages`/`hasNext` + `http.get` 响应头 + `opts.filters.pageSize`）；多脚本轮转公平合并（修复后续源被截断）；结果页搜索源多选（`/search/sources`）+ 标题多关键字；筛选入 URL；内置脚本 GBK→UTF-8 修复 | 后端 169 测试全绿、前端 `vue-tsc`+build 通过；实测 cosplaytele 131 图 / fourkhd 22 图详情可达、`album` 双源每页交替、cosplaytele 真实总数 3021 |
| A4.2/A4.3 + R10（已完成） | 搜索质量基建：URL 规范化去重、死链过滤（404/410）、脚本源健康分降级与冷却重试、结果质量提示；智能体前端：Markdown + 复制 + 停止 + 重试 + 推荐提问；搜索历史：登录云端 + 匿名本地、热词/相关搜索、单条删除与清空 | 后端 193 测试全绿、前端 `vue-tsc`+build 通过；新增 `search_history` 表；`/search/history`、`/search/hot`、`/search/suggest` 接口 |

---

## 12. 风险与预案

| 风险 | 影响 | 预案 |
| --- | --- | --- |
| 搜索引擎反爬升级 | 网页/图片源失效 | 策略模式多引擎互备；单源降级不影响聚合；预留官方 API 策略 |
| ES 与 MySQL 数据不一致 | 搜索结果过期 | 三种同步互补；全量同步兜底入口 |
| 爬虫拖慢聚合接口 | RT 超标 | 3s 超时熔断；线程池隔离；结果缓存（Caffeine 5min） |
| ik 分词器安装问题 | 索引建不起来 | 文档提供离线安装包步骤；compose 内置安装 |
| GitHub OAuth 网络不通 | 登录受阻 | 保留账号密码登录兜底；代理配置文档 |
