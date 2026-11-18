# NexusSearch 聚合搜索中台

> 一次输入，连接全部信息源：**网页（Bing/百度/搜狗聚合）+ 帖子（ES）+ 用户（MySQL）+ 图片（实时爬取）** 四源并发聚合搜索；对企业，则是一个"接入即搜索"的通用搜索中台。
>
> 全栈项目：Spring Boot 3 + JDK 17 + Elasticsearch 8 + MySQL 8 + Logstash ｜ Vue 3 + Vite + TS + Ant Design Vue 4
>
> 产品/PRD/编码规范文档见 [doc/](./doc/) 目录。

## ✨ 项目亮点（简历可写）

1. **设计模式实战**：门面（`SearchFacade` 统一搜索入口）+ 注册器（`DataSourceRegistry` 注入 `List` 自动发现数据源）+ 适配器（`PostDataSource` 等统一异构服务签名）+ 策略/模板方法（三搜索引擎爬虫骨架），**新增数据源零修改接入**（OCP，含验收自证桩）；
2. **接口优化**：`CompletableFuture` 并发聚合 + 双线程池隔离（查询/爬虫）+ 单源超时降级，聚合 RT ≈ 最慢单源（见 [压测报告](./doc/压测报告.md)）；
3. **三种数据同步方案**：业务双写（事务 afterCommit）+ 定时增量（窗口重叠补偿）+ Logstash JDBC 管道，含方案对比文档；
4. **生产级质量**：全局异常/统一返回体、BCrypt、SSRF 白名单爬虫、限流、敏感词 DFA、ArchUnit 架构守护测试、Docker Compose 一键部署。

## 🚀 快速启动

### 方式一：Docker Compose（推荐）

```bash
# 1. 先在宿主机打包前后端产物（容器只复制产物，不做构建）
mvn package -DskipTests          # 后端 → target/nexus-search.jar
cd frontend && npm ci && npm run build && cd ..   # 前端 → frontend/dist/

# 2. 准备环境变量（GitHub OAuth 可选，不配置不影响其余功能）
cp .env.example .env   # 按需填写

# 3. 一键启动（MySQL 建表 + ES+ik + Kibana + 后端 + 前端）
docker compose up -d --build

# 4. 访问
#    前端：http://localhost
#    后端 API：http://localhost:8101/api
#    Kibana：http://localhost:5601
```

### 方式二：本地开发

前置：JDK 17、Maven 3.9、Node 20、MySQL 8、Elasticsearch 8.11（需安装 [ik 分词器](https://github.com/infinilabs/analysis-ik/releases) 8.11.4）。

```bash
# 1. 初始化数据库与索引（全新库执行全部脚本；已有库按 a1→a9 顺序补增量）
mysql -uroot -p < sql/create_table.sql
mysql -uroot -p nexus_search < sql/a1_agent_favorite.sql
mysql -uroot -p nexus_search < sql/a2_subscription.sql
mysql -uroot -p nexus_search < sql/a3_discovery_item.sql
mysql -uroot -p nexus_search < sql/a3_taste_profile.sql
mysql -uroot -p nexus_search < sql/a4_llm_config.sql
mysql -uroot -p nexus_search < sql/a4_script_studio.sql
mysql -uroot -p nexus_search < sql/a5_search_history.sql
mysql -uroot -p nexus_search < sql/a6_cloud_schema_parity.sql
mysql -uroot -p nexus_search < sql/a7_post_rich_text.sql
mysql -uroot -p nexus_search < sql/a8_cloud_column_parity.sql
mysql -uroot -p nexus_search < sql/a9_llm_reranker.sql
# 在 ES 中执行 sql/post_index.es 里的语句（或用 Kibana Dev Tools 粘贴执行）

# 2. 启动后端（默认 active=local，读取环境变量或编辑 application-local.yml）
mvn spring-boot:run

# 3. 启动前端
cd frontend
npm install
npm run dev      # http://localhost:5173
```

### 初始账号

`admin / 12345678`（管理员，首次登录后请立即修改）。

## ⚙️ 配置说明

| 配置项 | 位置 | 说明 |
| --- | --- | --- |
| MySQL / ES 连接 | 环境变量 `MYSQL_*` `ES_*` | 凭据一律环境变量注入，禁止提交明文 |
| GitHub OAuth | 环境变量 `GITHUB_CLIENT_ID/SECRET` | [创建 OAuth App](https://github.com/settings/developers)，回调填 `http://localhost/oauth/redirect`；前端同步配 `VITE_GITHUB_CLIENT_ID` |
| 数据同步开关 | `nexus.sync.*` | 双写 / 定时增量 / 窗口 / 批量大小 |
| 爬虫行为 | `nexus.crawler.*` | 超时 / UA / 缓存 TTL / 重定向上限 |
| 搜索历史与热词 | `nexus.search.history-*` `nexus.search.hot-*` | 是否记录、统计窗口、缓存时间、每用户保留条数 |
| 搜索质量 | `nexus.search.quality.dead-link.*` | 死链过滤开关 / 单条超时 / 整页预算 / 缓存时间 |
| 源健康分降级 | `nexus.search.failure-skip-*` | 连续失败阈值与冷却时长，冷却结束自动重试 |
| 敏感词库 | `src/main/resources/sensitive_words.txt` | 管理端 `POST /api/sync/reload/words` 热更新 |

## 🧱 架构速览

```
前端 Vue3 ── /api ──> SearchController
                          │
                   SearchFacade（门面：并发编排/降级）
                   ├── WebSearchDataSource ── Bing/Baidu/Sogou 策略（模板方法 + 白名单爬虫）
                   ├── PostDataSource ── ES（双写/定时/Logstash 三路同步）
                   ├── UserDataSource ── MySQL
                   └── PictureDataSource ── 必应图片爬虫
                   （统一经 DataSourceRegistry 自动注册 —— 新增数据源零改动）
                          │
                   SearchResultProcessor（质量层：URL 归一化去重 / 死链过滤 / 源健康分）
```

设计细节：[PRD §5 设计模式规范](./doc/PRD.md) ｜ 编码约束：[编码要求](./doc/编码要求.md)。

## 🧪 测试与压测

```bash
mvn test          # 单元测试 + ArchUnit 架构守护测试
npm run build     # 前端类型检查 + 构建
jmeter -n -t doc/jmeter/nexus-search.jmx -l aggregate-report.jtl -e -o doc/jmeter/report-html
```

## 📄 许可与致谢

架构思路参考开源项目 [yuso（程序员鱼皮·聚合搜索）](https://github.com/liyupi)，代码为独立重写实现，仅用于学习交流。
