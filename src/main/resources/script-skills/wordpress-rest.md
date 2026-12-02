# WordPress REST API（图集/专栏站首选）

很多 cosplay/写真/博客站基于 WordPress，开启 REST 后可直接用官方接口，无需解析 HTML。

## 搜索文章
```
GET https://<site>/wp-json/wp/v2/posts?search=<keyword>&page=<page>&per_page=10&_embed=1
```
- `search`：关键词；`page` 从 1 开始；`per_page` 建议 ≤ 20。
- `_embed=1`：把 `_embedded['wp:featuredmedia'][0].source_url` 一并返回（封面图），**省一次请求**。
- 响应头 `X-WP-Total` / `X-WP-TotalPages` 给出总数（`http.get` 只能拿到 body，拿不到头，故用"满页即有下一页"策略）。

## 字段映射
```js
var arr = JSON.parse(JSON.parse(http.get(url)).body);
var items = arr.map(function (post) {
  var media = post._embedded && post._embedded['wp:featuredmedia'];
  var cover = media && media[0] && media[0].source_url ? media[0].source_url : '';
  return {
    kind: 'gallery',
    title: post.title && post.title.rendered ? post.title.rendered : '',
    url: post.link,
    galleryUrl: post.link,
    thumbUrl: cover,
    publishedAt: post.date,
    sourceUrl: post.link
  };
});
return { items: items };
```

## 详情页解析（相册内页）
详情页正文在 `post.content.rendered`（HTML）。图片按正文中 `<img>` 出现顺序排列：
```js
var html = post.content.rendered;
var imgs = [];
var re = /<img[^>]+src=["']([^"']+)["']/g, m;
while ((m = re.exec(html)) !== null) { imgs.push(m[1]); }
```
- 视频常在图片之前（iframe）；图集浏览页会按上传顺序展示。
- 用 `try/catch` 做预览降级，避免单字段异常拖垮整脚本。

## 注意
- 部分站关闭了 REST 或改名；先用 ≥2 个关键词抓 `wp-json/wp/v2/posts?search=` 验证结构再写脚本。
- `/wp-json` 返回 403/429/503 时，不代表整站不可用：改用 `/?s=关键词`（很多主题会 301 到 `/tag/关键词/`）、搜索表单或列表页继续。
- 可选接口失败不要设置全局 `blocked`；只有主站根页面也失败时才停止整次搜索。
- 图片 CDN 域名要一并加入 `allowedHosts`。
