/* nexus-script
{
  "name": "yandere",
  "searchType": "illustration",
  "displayName": "Yande.re 插画",
  "description": "moebooru 系高质量动漫插画站官方 JSON API，关键词请用英文角色名/系列名（如 elaina、toaru kagaku no railgun），精准度高",
  "requiresAuth": false
}
*/
function search(keyword, page, opts) {
  var limit = 20;
  if (opts && opts.filters && opts.filters.pageSize) {
    var n = parseInt(opts.filters.pageSize, 10);
    if (n > 0 && n <= 50) limit = n;
  }
  // yande.re 公开 JSON API：tags 支持多标签（+ 连接），encodeURIComponent 处理特殊字符
  var url = 'https://yande.re/post.json?tags='
    + encodeURIComponent(keyword) + '&page=' + page + '&limit=' + limit;
  var resp = JSON.parse(http.get(url));
  if (resp.status !== 200) {
    throw new Error('yandere HTTP ' + resp.status);
  }
  var posts = JSON.parse(resp.body);
  if (!posts || !posts.length) {
    return { items: [] };
  }
  var items = [];
  for (var i = 0; i < posts.length; i++) {
    var p = posts[i];
    if (!p.file_url && !p.sample_url) {
      continue;
    }
    // yande.re 标签为空格分隔字符串；tags 属性按类型前缀拆分（artist:/character: 等）
    var allTags = (p.tags || '').split(' ').filter(Boolean);
    var characters = allTags.filter(function (t) { return t.indexOf('character:') === 0; })
      .map(function (t) { return t.replace('character:', ''); });
    var author = allTags.filter(function (t) { return t.indexOf('artist:') === 0; })
      .map(function (t) { return t.replace('artist:', ''); }).slice(0, 1).join(', ');
    var plainTags = allTags.filter(function (t) { return t.indexOf(':') === -1; }).slice(0, 10);
    items.push({
      kind: 'image',
      title: characters.slice(0, 2).join(', ') || plainTags.slice(0, 3).join(', ') || ('yande.re #' + p.id),
      url: p.file_url || p.sample_url,
      thumbUrl: p.preview_url || p.sample_url || p.file_url,
      tags: plainTags,
      author: author,
      publishedAt: p.created_at ? new Date(p.created_at * 1000).toISOString().slice(0, 10) : '',
      sourceUrl: 'https://yande.re/post/show/' + p.id
    });
  }
  // moebooru 接口不返回总数：后端按"返回满一页即有下一页"渐进估算
  return { items: items, hasNext: posts.length >= limit };
}
