# RSS / Atom / JSON Feed

当站点没有 API 时，RSS/Atom/JSON Feed 是最稳的机器可读入口（结构稳定、不易随改版失效）。

## 常见地址
- `https://<site>/feed`、`/rss`、`/rss.xml`、`/atom.xml`、`/index.xml`
- WordPress：`https://<site>/feed/` 或 `https://<site>/category/<x>/feed/`
- JSON Feed：`https://<site>/feed.json`

## 识别
- 先在 HTML `<head>` 找 `<link rel="alternate" type="application/rss+xml" href="...">`。
- Content-Type 为 `application/rss+xml` / `application/atom+xml` / `application/feed+json`。

## 解析建议
沙箱无 XML 解析器，用正则提取 `<item>` / `<entry>`（RSS 结构简单，可行）：
```js
var body = JSON.parse(http.get(url)).body;
var items = [];
var re = /<item>([\s\S]*?)<\/item>/g, m;
while ((m = re.exec(body)) !== null) {
  var block = m[1];
  var title = (block.match(/<title><!\[CDATA\[([\s\S]*?)\]\]><\/title>/) || block.match(/<title>([\s\S]*?)<\/title>/) || [])[1] || '';
  var link = (block.match(/<link>([\s\S]*?)<\/link>/) || [])[1] || '';
  items.push({ kind: 'image', title: title, url: link, sourceUrl: link });
}
return { items: items };
```
JSON Feed 直接 `JSON.parse` 后取 `items[].title/url/attachments`。

## 注意
- RSS 通常只给最新 N 条、分页有限，`page > 1` 可能无意义；不要谎报分页能力。
- 适合"订阅更新流"类需求；关键词筛选能力弱，通常需在结果里按标题过滤。
