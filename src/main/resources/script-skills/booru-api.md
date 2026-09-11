# Booru 系 JSON API（Danbooru / Gelbooru / yande.re / Konachan / Safebooru）

## 通用形态
多数 booru 提供 `/post.json` 或 `/posts.json`，返回帖子数组；关键词即标签（空格分隔多标签，默认 AND）。

### yande.re / Konachan（moebooru）
```
https://yande.re/post.json?tags=<tags>&page=<page>&limit=<limit>
```
返回数组，元素字段：`id, file_url, sample_url, preview_url, tags（空格分隔字符串）, author, created_at, width, height, rating`。
```js
var url = 'https://yande.re/post.json?tags=' + encodeURIComponent(keyword)
  + '&page=' + page + '&limit=20';
var list = JSON.parse(http.get(url)).body ? JSON.parse(JSON.parse(http.get(url)).body) : [];
```
> 注意：`http.get` 返回的是 `{status, body}` 的 JSON 字符串；body 才是源站响应文本，需二次 `JSON.parse`。

### Danbooru（`/posts.json`）
`https://danbooru.donmai.us/posts.json?tags=<tags>&page=<page>&limit=20`
字段：`id, file_url, large_file_url, preview_file_url, tag_string, tag_string_artist, rating, created_at, width, height`。

### Gelbooru（`/index.php?page=dapi&s=post&q=index&json=1`）
```
https://gelbooru.com/index.php?page=dapi&s=post&q=index&json=1&tags=<tags>&pid=<page-1>&limit=20
```
字段：`id, file_url, preview_url, tags, owner, created_at, width, height, rating`。

## 统一映射建议
```js
{
  kind: 'image',
  title: p.tag_string || p.tags || ('#' + p.id),
  url: p.file_url || p.large_file_url,
  thumbUrl: p.preview_url || p.preview_file_url || p.sample_url,
  tags: (p.tag_string || p.tags || '').split(' ').slice(0, 20),
  author: p.tag_string_artist || p.author || p.owner,
  publishedAt: p.created_at,
  sourceUrl: 'https://<site>/posts/' + p.id
}
```

## 注意
- 标签用英文（角色/作品/画师），中文关键词命中率低。
- 部分站点需 `Referer`；可在 `http.get(url, {Referer: '...'})` 传入（域名仍须在白名单）。
- 限速敏感：不要翻太多页，一次执行控制在少量请求。
