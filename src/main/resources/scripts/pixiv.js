/* nexus-script
{
  "name": "pixiv",
  "searchType": "illustration",
  "displayName": "Pixiv 插画",
  "description": "Pixiv 官方 ajax 接口，适合找高质量原创作画；匿名访问可能被限流（HTTP 403），用户提供登录 Cookie 后可用，拒绝提供时请改用其他源",
  "requiresAuth": true
}
*/
function search(keyword, page, opts) {
  var word = encodeURIComponent(keyword);
  var url = 'https://www.pixiv.net/ajax/search/artworks/' + word
    + '?word=' + word + '&order=date_d&mode=safe&p=' + page
    + '&s_mode=s_tag&type=all&lang=zh';
  var headers = {
    // Pixiv 要求 Referer/UA 匹配站点，否则可能 403
    'Referer': 'https://www.pixiv.net/',
    'Accept': 'application/json'
  };
  // 用户可选提供的登录凭据（PHPSESSID）；拒绝提供则匿名尝试，仍失败就抛错换源
  if (opts && opts.cookie) {
    headers['Cookie'] = String(opts.cookie);
  }
  var resp = JSON.parse(http.get(url, headers));
  if (resp.status !== 200) {
    throw new Error('pixiv HTTP ' + resp.status + '（可能需要登录 Cookie）');
  }
  var body = JSON.parse(resp.body);
  if (!body || body.error || !body.body || !body.body.illustManga) {
    return { items: [] };
  }
  var data = body.body.illustManga.data || [];
  var total = body.body.illustManga.total;
  var items = [];
  for (var i = 0; i < data.length; i++) {
    var d = data[i];
    if (!d.id) {
      continue;
    }
    items.push({
      kind: 'image',
      title: d.title || ('pixiv #' + d.id),
      url: 'https://www.pixiv.net/artworks/' + d.id,
      thumbUrl: d.url || '',
      tags: (d.tags || []).slice(0, 10),
      author: d.userName || '',
      publishedAt: d.publishDate || '',
      sourceUrl: 'https://www.pixiv.net/artworks/' + d.id
    });
  }
  // Pixiv ajax 返回 total 总数（可换算真实页数）
  var result = { items: items };
  if (typeof total === 'number' && total >= 0) {
    result.total = total;
  }
  return result;
}
