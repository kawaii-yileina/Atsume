# 通用爬虫最佳实践（请求整形 / 分页 / 限速 / 容错）

## 请求整形
- 真实 `User-Agent`；需要时带 `Referer`（图片 CDN 常校验）、`Accept-Language`。
- 参数必须 `encodeURIComponent`（中文/空格/特殊字符）。
- 优先官方 API > RSS/JSONFeed > HTML 解析。

## 分页
- 明确源站分页语义：`page`（从 0 或 1）、`offset`、`cursor`、`since_id`。
- 拿不到总数时：返回满一页 → 认为有下一页。
- 不要一次抓太多页；单次执行请求数有上限。

## 限速与礼貌
- 遵守 `robots.txt`；控制请求频率（系统已有每主机限速，脚本内也不要循环高频请求）。
- 失败重试最多 1~2 次、退避；对 429/5xx 不要死磕。

## 容错（关键）
- 每个字段做缺省与类型容错：`p.url || p.file_url || ''`。
- 数值字段用 `parseInt(x, 10) || 0`。
- 列表字段用 `Array.isArray(x) ? x : String(x || '').split(/[\s,]+/)`。
- 单条解析失败 `try/catch` 跳过，不要让整脚本抛错。
- 空结果返回 `{ items: [] }`。

## 选择器/结构判断（HTML 场景）
- 先抓 ≥2 个不同关键词的响应，对比结构是否一致（动态渲染站点结构可能不稳定）。
- 若页面内容由 JS 渲染、静态 HTML 里没有数据，优先找其背后的 XHR/JSON 接口（在页面源码里搜 `api`、`ajax`、`wp-json`、`graphql`）。

## 反爬与凭据
- 需要登录的源：在 meta 声明 `requiresAuth: true`，**不要**在脚本里硬编码 Cookie/Token（会被静态扫描拦截）。
- 凭据由用户在"连接数据源"里提供，按 host 注入；脚本无需也无法读取明文凭据。
