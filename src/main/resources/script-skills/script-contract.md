# 脚本契约（NexusSearch 沙箱）

## 元数据头（必须放在文件最前）
```js
/* nexus-script
{
  "name": "example",
  "searchType": "illustration",
  "displayName": "示例源",
  "description": "一句话能力描述",
  "requiresAuth": false,
  "allowedHosts": ["api.example.com", "cdn.example.com"],
  "filters": ["tagsInclude", "tagsExclude", "author", "sort"]
}
*/
```
- `name` 必须与文件名一致，全局唯一，小写字母/数字/下划线。
- `searchType` 必须是：`illustration`（单图）或 `album`（图集专栏）。
- `allowedHosts` **必填**：脚本出网只会命中这里的域名（与全局白名单取交集）。
- `filters` 声明脚本支持的统一筛选维度（见下），**未声明的维度不会被验证**。

## 唯一入口函数
```js
function search(keyword, page, opts) {
  // page 从 1 开始；返回对象必须含 items 数组
  return { items: [ /* ... */ ] };
}
```

## item 字段契约
| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `kind` | 否 | `image`（单图，默认）或 `gallery`（图集） |
| `title` | 是 | 标题 |
| `url` | 是 | 主地址：单图为原图/详情页；图集为相册页 |
| `thumbUrl` | 否 | 缩略图（无则用 url） |
| `galleryUrl` | kind=gallery 时必填 | 相册详情页地址 |
| `tags` | 否 | 标签字符串数组（角色/作品/风格，用于画像） |
| `author` | 否 | 作者/画师 |
| `publishedAt` | 否 | 发布时间（ISO 或站点原生格式） |
| `sourceUrl` | 否 | 原帖地址（收藏键用，无则取 url） |

## 网络访问（唯一出口）
```js
var resp = JSON.parse(http.get(url));          // { status: 200, body: "...", headers: { "x-wp-total": "42" } }
var resp2 = JSON.parse(http.get(url, headers)); // headers 为对象，如 { "Referer": "https://..." }
```
- **仅支持 GET**；返回 JSON 字符串，必须 `JSON.parse`。
- `resp.headers` 是**小写键**的响应头（首个值）：可用于读取源站分页元信息（如 WordPress 的 `x-wp-total` / `x-wp-totalpages`）。
- 无其他宿主 API：不能用 `Java`、`Packages`、`require`、文件/进程；没有 `fetch`/`XMLHttpRequest`。
- 域名必须在 `allowedHosts` 内；http 自动升级为 https；不跟随重定向。
- 单次执行请求数有上限、每主机有限速；请合并请求、避免循环里高频请求。
- `console.log/warn/error` 可用，仅用于调试。

## 分页（返回分页元信息，让前端能显示真实页数）
```js
function search(keyword, page, opts) {
  // opts.filters.pageSize：后端分配给本脚本的每页条数（多脚本时会均分），应尽量遵守
  return {
    items: [ /* ... */ ],
    total: 1234,        // 可选：匹配到的总条数（真实值，最推荐）
    totalPages: 62,     // 可选：总页数（源站直接给出时用）
    hasNext: true       // 可选：是否还有下一页（拿不到 total 时用）
  };
}
```
- 能拿到真实总数时**务必返回** `total` 或 `totalPages`，前端分页器会显示准确页数。
- 三者都不返回时，后端按"返回满一页即认为有下一页"渐进估算。
- `page` 从 1 开始；源站分页参数需自行映射（如 `page`、`offset`、`cursor`）。

## 图集详情 detail(url)（如果搜索结果是一个网页链接（新页面）的情况下必须实现这个方法，便于客户能够显示详细信息，详细信息页有可能还有分页，必须得全部解析出来）
```js
function detail(url) {
  // url 为搜索结果的 galleryUrl；自行解析该站点内页结构
  return {
    title: '标题',
    cover: '封面图地址',
    items: [ { type: 'image', url: 'https://...jpg' }, { type: 'video', url: 'https://.../embed/xxx' } ]
  };
}
```
- 未实现时后端会回退到 WordPress 接口 / 通用 HTML 解析，但**页面结构特殊的站点必须实现本函数**，否则详情页打不开。
- `items` 顺序即展示顺序；`type` 取 `image`（默认）或 `video`（iframe 嵌入）。
- `detail` 出错或返回空 `items` 时后端会继续尝试回退解析。

## 统一筛选（opts.filters）
`opts` 形如 `{ filters: { tagsInclude: ["a"], tagsExclude: ["b"], rating: "safe", minWidth: 800, minHeight: 600, mediaType: "image", author: "x", dateFrom: "2024-01-01", dateTo: "2024-12-31", sort: "newest", pageSize: 20 } }`
- `pageSize` 由后端注入（本页应返回的条数），即使不声明也要遵守。
- 只处理你在 `filters` 里声明过的维度；未声明的忽略。
- 每个声明的维度都必须真实生效（系统会实测验证，谎报会被打回）。

## 容错要求
- 字段缺失/类型漂移要降级（如 `p.url || p.file_url || ''`），不要让整脚本抛错。
- 空结果返回 `{ items: [] }`，不要抛异常。
