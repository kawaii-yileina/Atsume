# 本站已验证脚本范式（运行时验证，非通用保证）

以下为 Atsume 三个内置脚本的真实范式，可作为起点参考。**站点私有接口属逆向知识，改版即可能失效，靠运行时实测 + 自愈兜底。**

## 范式一：moebooru JSON API（yandere.js）
- 形态：`GET /post.json?tags=&page=&limit=`，返回数组。
- 关键：`http.get` 返回 `{status, body}`，body 是字符串，需二次 `JSON.parse`。
- 映射：`file_url/sample_url/preview_url`，`tags` 空格分隔 → split。

## 范式二：需 Referer 的 ajax（pixiv.js）
- 形态：`GET /ajax/search/artworks/<word>?word=<word>&p=<page>`，需 `Referer: https://www.pixiv.net/`。
- 响应是嵌套 JSON（`body.illustManga.data`）。
- 需登录时 meta 声明 `requiresAuth: true`，由用户提供凭据；图片 `i.pximg.net` 由服务端图片代理按看图人凭据注入。
- 缩略图需 `no-referrer` 语义（前端已处理）。

## 范式三：WordPress REST + 正文解析（cosplaytele.js）
- 搜索：`/wp-json/wp/v2/posts?search=&page=&per_page=&_embed=1`。
- 封面：`_embedded['wp:featuredmedia'][0].source_url`。
- 详情：正文 `content.rendered` 内按顺序取 `<img>`；视频（iframe）在图片之前。
- 预览降级：字段解析包 `try/catch`。
- REST 兜底：`/wp-json` 返回 403/429/503 时改用 `/?s=关键词`、`/tag/关键词/` 或搜索表单，不要设置全局 `blocked`。

## 范式四：番剧视频站（详情页 → 播放页 → iframe → m3u8）
- 详情页只提供标题、封面和剧集列表，剧集链接通常是 `/play/...` 页面。
- 先抓播放页，再找页面里的播放器 iframe。
- 抓 iframe 页面，从播放器配置或脚本变量里提取真实视频地址。
- 最终 `units[].url` 放直链视频，不要放详情页、播放页或 iframe 地址。
- 详情页、播放页和 iframe 域名都要写进 `allowedHosts`。

## 共同要点
1. `JSON.parse(http.get(url))` 拿到 `{status, body}`；body 可能仍需再解析。
2. `encodeURIComponent` 关键词与分页参数。
3. 域名全部列入 `allowedHosts`（含图片 CDN 和视频解析中间页）。
4. 字段缺省容错，空结果返回 `{items: []}`。
5. 不要硬编码任何 Cookie/Token。
