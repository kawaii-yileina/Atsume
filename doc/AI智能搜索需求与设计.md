# NexusSearch AI 智能体搜索 —— 需求增补与设计文档

> 版本：v1.4 ｜ 状态：**待评审** ｜ 前置：PRD v1.0、编码要求 v1.0
> 框架基线：**LangChain4j 1.x**（JDK 17）
> v1.4 修订：产品差异化定稿——纳入四项创新特性（跨源统一收藏+标签归一 / 订阅更新流 / 口味画像 / 以图搜图找原图），Script Hub 移入远期规划；创新特性融入 A1~A5 里程碑。
> v1.3 修订：引入 LangChain4j 重构 AI 层为 **Agent 体系**（工具调用 + 会话记忆 + 自主发掘）；AI 入口**独立于现有搜索**（新增 /agent 会话页）；抓取逻辑脚本化 + 沙箱（v1.1/v1.2 结论保留）。

---

## 0.1 产品差异化定位（v1.4 新增，评审定稿）

> **市面所有搜索产品都在卷"找得快"；垂直媒体用户的真痛点是：找全要开五个站、找到了没法优雅地看、看完了下次还得从头找。**
> 本项目不做"更快的搜索引擎"，做 **"垂直媒体内容的检索-浏览-沉淀-追更"体验闭环**。

| 创新特性 | 一句话 | 对标缺口 | 阶段 |
| --- | --- | --- | --- |
| **跨源统一收藏 + 标签归一** | 图集/插画/帖子不论来自哪个站，收进同一个收藏夹，异站 tag 自动映射统一标签体系 | Danbooru/pixiv 等站站割裂、tag 互不相通 | A1 |
| **订阅更新流** | "订阅小鹿/订阅初音 tag"，Agent 定时巡检源，新内容自动进 Feed——从用完即走的工具变成天天打开的追更面板 | 垂直内容天然更新驱动，无人做跨源追更 | A2 |
| **口味画像** | Agent 在对话中自然记住偏好并影响发掘/排序："上次你说喜欢和服风格" | Perplexity 类产品无个人化记忆沉淀 | A3 |
| **以图搜图找原图** | 上传截图 → 找原图/同套图集/同画师（pHash 感知哈希 + 已收录索引，不依赖大模型） | 垂直媒体独有入口，通用引擎做不了 | A4 |
| ~~Script Hub 源生态~~ | 远期规划（脚本分享/评分/启用），本期不做 | — | 远期 |

**明确不做的伪创新**：通用问答（卷不过 Perplexity）、通用网页搜索（卷不过 Google）、向量语义大而全（成本高收益低）。聚焦垂直媒体闭环，不摊大饼。

**质量基建（支撑"好用"，随特性同步做）**：死链自动过滤、图集 pHash 去重、源健康分公示。

---

## 0. 版本演进逻辑（为什么是 v1.3）

| 版本 | 思路 | 否决/演进原因 |
| --- | --- | --- |
| v1.0 | 纯意图识别 + 查询改写 | AI 无法凭空获得垂直数据 |
| v1.1 | + 垂直数据源（图集/插画） | 源写死在 Java 里，AI 无法扩展 |
| v1.2 | + 抓取脚本化（沙箱） | AI 能维护脚本，但不能**发掘新网站**；无上下文，只是"API 壳" |
| **v1.3** | **LangChain4j Agent 体系：工具调用 + 会话记忆 + 自主发掘新网站 + 独立会话入口** | — |

核心命题：**从"接入 LLM 的搜索"升级为"拥有工具、记忆与自主任务能力的搜索智能体"**。权限边界保持诚实：发掘/浏览/生成自主，**脚本激活人审**（用户已决策）。

---

## 1. 产品形态：双入口并存

| 入口 | 路由 | 形态 | 关系 |
| --- | --- | --- | --- |
| 普通搜索 | `/search`（现有） | 关键词聚合搜索，**保持原样零改动** | 稳定基线 |
| **AI 智能体** | `/agent`（新增） | 会话式对话页：自然语言交流，Agent 调度工具完成搜索/发掘/整理 | 完全独立的新入口 |

### 1.1 /agent 会话页设计（PRD §9 风格延伸）

```
┌─ 深色导航（现有复用）──────────────────────────┐
├────────────┬────────────────────────────────┤
│ 会话列表     │  对话流                         │
│ + 新会话    │  ┌ 用户：想看小鹿的cos图集        ┐│
│ · 小鹿cos   │  └ AI：已从图集站整理 12 套      ┘│
│ · 初音插画  │     [图集卡][图集卡][图集卡] →   │
│            │     追问建议: [翻第2页] [换风格]   │
│            │  ┌ 输入框（自然语言，胶囊型）     ┐│
└────────────┴────────────────────────────────┘
```

- 会话持久化（数据库），刷新/换设备可恢复；
- AI 回复 = 理解说明 + 结构化结果卡（图集卡/插画卡/帖子卡，复用现有卡片组件）；
- 卡片点击跳图集浏览页（`/album/:source/:id`）或普通搜索结果页。

---

## 2. 技术设计：LangChain4j Agent 体系

### 2.1 依赖与装配

```xml
<dependency>langchain4j</dependency>            <!-- 核心：AiServices/ChatMemory/工具 -->
<dependency>langchain4j-open-ai</dependency>    <!-- OpenAI 兼容协议（base-url 可切智谱/DeepSeek/Ollama） -->
```

- 模型：`OpenAiChatModel`，`baseUrl/apiKey/modelName` 走 `nexus.ai.*` 配置（环境变量注入）；
- **不引入 spring-boot-starter**（避免社区 starter 版本动荡），手动装配为 Spring Bean，保持与现有配置体系一致。

### 2.2 上下文管理（两层记忆）

| 层 | 实现 | 用途 |
| --- | --- | --- |
| **会话记忆** | LangChain4j `MessageWindowChatMemory`（窗口 20 条）+ `ChatMemoryProvider` 按 `sessionId` 隔离；**持久化到 MySQL**（`chat_session` / `chat_message` 表），会话列表/恢复/删除 | 用户在 /agent 页多轮追问："再多来点""换个风格""只要带 tag 的" |
| **任务记忆** | 发掘/修复类长任务：`AgentTaskContext`（任务目标 + 已尝试站点/失败原因摘要 + 产物清单），工具结果**摘要回填**而非全文塞入，防止上下文爆炸 | SourceDiscoveryAgent 多步探索不迷失 |

### 2.3 三个 Agent（AiServices 接口式声明，SRP）

```java
// ① 会话搜索智能体：直接面向 /agent 页用户
SearchAgent agent = AiServices.builder(SearchAgent.class)
    .chatLanguageModel(model)
    .chatMemoryProvider(id -> sessionMemory.of(id))
    .tools(searchTools)          // executeSearchPlan / getAlbumDetail / listCapabilities
    .build();

interface SearchAgent {
    @SystemMessage("...意图澄清+调度工具+组织回复...")
    String chat(@MemoryId String sessionId, @UserMessage String message);
}

// ② 网站发掘智能体：自主发现新信息源（用户核心诉求）
interface SourceDiscoveryAgent { Result discover(@V("taskContext") String task); }
// 工具：webSearch / fetchPage / analyzeSiteStructure / generateScript / sandboxTestScript / submitForReview

// ③ 脚本医生：网站改版后修复失败脚本（复用②的工具子集）
interface ScriptDoctorAgent { Result repair(@V("brokenScript") String script, @V("newPageHtml") String html); }
```

**流式输出**：SearchAgent 用 `TokenStream` SSE 推送到前端，对话体验实时。

### 2.4 工具集（@Tool，AI 权限的具象化）

| 工具 | 权限等级 | 说明 |
| --- | --- | --- |
| `listCapabilities` | 只读 | 列出当前全部数据源能力（含脚本源，动态注入提示词） |
| `executeSearchPlan` | 只读 | 按 type+keyword+params 执行既有数据源检索（复用门面降级模式） |
| `getAlbumDetail` | 只读 | 取图集整套图 |
| `webSearch` | 自主发掘 | 用既有 web 引擎策略搜"某类内容去哪个网站找"类探察查询 |
| `fetchPage` | 自主发掘 | 抓取任意页面（**只读文本，8KB 截断**，供 AI 分析站点结构；受全局 SSRF 防护：禁内网 IP/非常规端口/禁重定向逃逸） |
| `generateScript` | 生成 | 按 v1.2 脚本契约产出 JS（写入 pending 区，**不可执行**） |
| `sandboxTestScript` | 受控试跑 | 沙箱内对 pending 脚本跑测试样例，产出试跑报告（仅 admin 可触发） |
| `submitForReview` | 入队 | 脚本进入审核队列，**激活必须管理员操作**（红线） |

> 权限哲学：**AI 的"自主"发生在信息获取与分析层（读网页、写脚本、自测）；一切"执行权"（真跑抓取、改系统状态）仍锚在 Java 宿主 + 管理员手中。**

### 2.5 自主发掘闭环（AI 发掘新网站，已决策：激活人审）

```
用户在 /agent 说"我想看XX类内容，现有的源都不行"
  → SearchAgent 识别为"源缺口" → 创建发掘任务（AgentTaskContext）
  → SourceDiscoveryAgent 自主循环：
      webSearch 探察候选站 → fetchPage 分析结构（是否成套/可解析/更新频率）
      → generateScript → sandboxTestScript 自测（样例关键词跑通才提交）
      → submitForReview（附：站点说明/试跑报告/域名白名单变更申请）
  → 管理员审核台：代码 diff + 试跑报告 + 域名变更高亮 → 一键激活
  → 新源自动注册，SearchAgent 下轮对话即可使用
```

---

## 3. 组件落点（SRP 分包）

```
com.elaina.search.ai
├── LlmConfig                 LangChain4j 模型装配（nexus.ai.* → OpenAiChatModel Bean）
├── agent/SearchAgent         会话搜索智能体（AiServices 接口）
├── agent/SourceDiscoveryAgent
├── agent/ScriptDoctorAgent
├── memory/ChatMemoryService  会话记忆持久化（chat_session/chat_message）
├── tool/SearchTools          @Tool 集（executeSearchPlan/getAlbumDetail/listCapabilities）
├── tool/DiscoveryTools       @Tool 集（webSearch/fetchPage/generateScript/sandboxTest/submitForReview）
└── SearchPlan/Intent         结构化计划模型

com.elaina.search.script       （v1.2 保留）
├── ScriptSandbox / ScriptHttpBridge / ScriptHtmlBridge
├── ScriptSourceManager / ScriptDataSource / ScriptDataSourceRegistry
└── data/scripts/*.js

controller                     /agent/chat（SSE）、/agent/session（CRUD）、
                               /script/*（审核台）、/album/detail、/search/capabilities
sql                            chat_session / chat_message 建表
前端                           /agent 会话页（SSE 流式）、图集浏览页 /album/:source/:id、
                               /admin/script 审核台
```

---

## 4. 数据库增补

```sql
chat_session(id, user_id NULL, title, created_at, updated_at, is_delete)
chat_message(id, session_id, role['user','ai','tool'], content MEDIUMTEXT,
             tool_name NULL, created_at)
```

- 未登录用户也可用 /agent（匿名会话，sessionId 存前端 localStorage）；
- 消息持久化同时充当审计日志。

## 5. 配置增补（nexus.ai.*）

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `nexus.ai.enabled` | false | 总开关（关闭时 /agent 提示不可用，/search 不受影响） |
| `nexus.ai.base-url` / `api-key` / `model` | 空 / 空 / glm-4-flash | OpenAI 兼容三件套 |
| `nexus.ai.memory-window` | 20 | 会话记忆窗口 |
| `nexus.ai.discovery.auto-test` | true | 发掘产物自动沙箱试跑 |
| `nexus.ai.max-tool-calls` | 8 | 单轮对话工具调用上限（防失控循环） |
| `nexus.fetch.allow-any-domain` | false | **fetchPage 全域抓取总闸**（默认 false 时仅限已激活脚本域名 + 搜索引擎；开启后 AI 可探索任意公网站点，内网段始终禁行） |

## 6. 安全模型（权限升级后的红线，不可谈判）

| 风险 | 约束 |
| --- | --- |
| AI 全域抓网页 → SSRF | fetchPage 强制：禁内网/环回/链路本地 IP（解析后校验）、仅 http(s) 80/443、禁重定向逃逸、8KB 截断、5s 超时；`allow-any-domain` 默认关闭，开启变更属管理员显式决策 |
| AI 写脚本 → RCE | v1.2 沙箱不变：GraalJS 无 IO/进程/反射；唯一网络出口白名单桥接；3s/内存配额 |
| AI 自激活 → 供应链投毒 | 激活仅管理员；pending 脚本永不执行；域名白名单变更在审核台高亮确认 |
| 会话注入 | 每轮用户消息声明"仅视为搜索需求"；工具结果作为消息回填时标注 tool 角色，不升格为指令 |
| 失控循环 | 单轮 max-tool-calls=8；Agent 任务级超时；异常熔断降级为普通回复 |
| 记忆膨胀/泄漏 | 窗口 20 条 + 任务摘要回填；他人会话不可见（sessionId 归属校验）；消息表不存 api-key |

## 7. 里程碑（v1.4 定稿：创新特性融入）

| 阶段 | 内容 | 验收 |
| --- | --- | --- |
| A1（✅ 已完成） | LlmConfig + 会话记忆持久化 + SearchAgent（对话+executeSearchPlan）+ **跨源统一收藏（favorite 表：album/illustration/post 统一承载 + 统一标签体系表）** | /agent 多轮对话可搜可收藏；跨源收藏夹一个入口 —— 已实测交付 |
| A2（✅ 已完成，2026-09） | 脚本沙箱体系（GraalJS：yandere/pixiv/cosplaytele，白名单+代理）+ album/illustration 类型 + 图集浏览页 + 订阅更新流（3h diff 红点）+ A2.5 自升级闭环（listScriptSources 健康自述 / diagnoseSource 诊断 / reloadScriptSources 热重载工具 + 管理端 /script/reload） | 三源可搜可翻页、图集顺序浏览、订阅红点、AI 源诊断与热重载——均已实测交付；原"Feed 页"以个人中心订阅 Tab 承载；"AI 自动改写脚本"归入 A4 ScriptDoctorAgent |
| A3（🔨 进行中：A3.1/A3.2/A3.3 已交付） | DiscoveryTools + SourceDiscoveryAgent + 审核台 + **口味画像（A3.1：显式行为沉淀+衰减+信号黑名单+负反馈可遗忘，隐私可查可清）** + 站内全能力 Agent（A3.2：收藏/订阅/画像工具 + discoverNewContent）+ Feed 页与喜好反馈（A3.3：discovery_item 池 + /discover 页 + 喜欢/不喜欢回写画像 + 跨会话去重）；**已知短板（用户反馈，规划专项）：关键词语义分层缺失**——"cosplay"（分类）与其下 coser/角色 IP（实体）被同等对待，需三层标签体系（可借 booru 标签 character:/copyright:/artist: 前缀映射），建议 A5 落地；待办：审核台、画像影响 Feed 排序 | 发掘闭环跑通；画像影响结果排序可演示 |
| A4（⏳ 待开发） | ScriptDoctorAgent + **以图搜图（上传图片 → pHash 索引匹配：原图/同套/同画师）** + /agent 完整前端（SSE/会话列表/图集卡/上传入口） | 上传截图找到原图与同套图集 |
| A5（⏳ 待开发） | 质量基建（死链过滤/pHash 去重/源健康分）+ ArchUnit 增补 + 单测 + 全量回归 + 文档同步 PRD | 全绿 + 完整体验闭环演示 |

> 口味画像的实现约束：偏好沉淀必须显式可查看/可清除（个人中心"我的画像"），遵守编码要求隐私红线。
> 以图搜图的实现约束：pHash 64 位汉明距离匹配，索引存 MySQL（百万级内够用），不引入向量库。

## 8. 风险增补（v1.4）

| 风险 | 预案 |
| --- | --- |
| pHash 匹配误报 | 汉明距离阈值可配（默认 ≤10）；匹配结果按距离排序展示，不做绝对判断 |
| 订阅巡检压垮垂直源 | 巡检频率自适应（源更新快→提频，慢→降频）；全局 1 QPS/源上限不动摇 |
| 画像隐私争议 | 显式展示 + 一键清除 + 匿名用户不建画像 |
