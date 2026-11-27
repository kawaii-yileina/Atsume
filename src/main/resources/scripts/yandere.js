/* atsume-script
{
  "name": "yandere",
  "searchType": "illustration",
  "displayName": "Yande.re 插画",
  "description": "moebooru 系高质量动漫插画站官方 JSON API，关键词请用英文角色名/系列名（如 elaina、toaru kagaku no railgun），精准度高",
  "requiresAuth": false,
  "allowedHosts": ["yande.re"],
  "filters": ["tagsInclude", "tagsExclude", "rating", "minWidth", "minHeight", "author", "dateFrom", "dateTo", "sort"]
}
*/
function hasAll(itemTags, wanted) {
  if (!wanted || !wanted.length) return true;
  for (var i = 0; i < wanted.length; i++) {
    var term = String(wanted[i] || '').toLowerCase();
    if (term && itemTags.indexOf(term) < 0) return false;
  }
  return true;
}

function hasAny(itemTags, unwanted) {
  if (!unwanted || !unwanted.length) return true;
  for (var i = 0; i < unwanted.length; i++) {
    var term = String(unwanted[i] || '').toLowerCase();
    if (term && itemTags.indexOf(term) >= 0) return false;
  }
  return true;
}

function inDateRange(value, from, to) {
  var time = value ? new Date(value).getTime() : NaN;
  if (isNaN(time)) return true;
  if (from && time < new Date(from + 'T00:00:00Z').getTime()) return false;
  if (to && time > new Date(to + 'T23:59:59Z').getTime()) return false;
  return true;
}

function search(keyword, page, opts) {
  var f = (opts && opts.filters) || {};
  var limit = 20;
  if (f.pageSize) {
    var n = parseInt(f.pageSize, 10);
    if (n > 0 && n <= 50) limit = n;
  }
  if (f.mediaType && f.mediaType !== 'image') {
    return { items: [] };
  }

  var query = [];
  // moebooru 标签为下划线分隔（hatsune_miku）；多词关键词自动转换，逗号可显式分隔多标签
  var normalizedKeyword = String(keyword || '').trim().toLowerCase().replace(/\s+/g, '_');
  if (normalizedKeyword) query.push(normalizedKeyword);
  var include = f.tagsInclude || [];
  var exclude = f.tagsExclude || [];
  for (var i = 0; i < include.length; i++) {
    if (include[i]) query.push(include[i]);
  }
  for (var j = 0; j < exclude.length; j++) {
    if (exclude[j]) query.push('-' + exclude[j]);
  }
  if (f.author) query.push('artist:' + f.author);
  if (f.rating) {
    var rating = String(f.rating).toLowerCase();
    if (rating === 'safe') query.push('rating:s');
    else if (rating === 'questionable') query.push('rating:q');
    else if (rating === 'explicit') query.push('rating:e');
  }
  if (f.sort === 'popular') query.push('order:score');
  else query.push('order:date');

  var url = 'https://yande.re/post.json?tags='
    + encodeURIComponent(query.join(' ')) + '&page=' + page + '&limit=' + limit;
  var resp = JSON.parse(http.get(url));
  if (resp.status !== 200) {
    throw new Error('yandere HTTP ' + resp.status);
  }
  var posts = JSON.parse(resp.body);
  if (!posts || !posts.length) {
    return { items: [] };
  }
  var items = [];
  for (var k = 0; k < posts.length; k++) {
    var p = posts[k];
    if (!p.file_url && !p.sample_url) {
      continue;
    }
    var allTags = (p.tags || '').split(' ').filter(Boolean);
    var lowered = allTags.map(function (t) { return t.toLowerCase(); });
    var publishedAt = p.created_at
      ? new Date(p.created_at * 1000).toISOString().slice(0, 10) : '';
    if (!hasAll(lowered, include) || !hasAny(lowered, exclude)) continue;
    if (f.author && lowered.indexOf('artist:' + String(f.author).toLowerCase()) < 0) continue;
    if (f.minWidth && Number(p.width) < Number(f.minWidth)) continue;
    if (f.minHeight && Number(p.height) < Number(f.minHeight)) continue;
    if (!inDateRange(publishedAt, f.dateFrom, f.dateTo)) continue;
    // yande.re 标签为空格分隔字符串；tags 属性按类型前缀拆分（artist:/character: 等）
    var characters = allTags.filter(function (t) { return t.indexOf('character:') === 0; })
      .map(function (t) { return t.replace('character:', ''); });
    var author = allTags.filter(function (t) { return t.indexOf('artist:') === 0; })
      .map(function (t) { return t.replace('artist:', ''); }).slice(0, 1).join(', ');
    var plainTags = allTags.filter(function (t) { return t.indexOf(':') === -1; }).slice(0, 6);
    var typedTags = allTags.filter(function (t) {
      return t.indexOf('character:') === 0 || t.indexOf('copyright:') === 0 || t.indexOf('artist:') === 0;
    }).slice(0, 6);
    items.push({
      kind: 'image',
      title: characters.slice(0, 2).join(', ') || plainTags.slice(0, 3).join(', ') || ('yande.re #' + p.id),
      url: p.file_url || p.sample_url,
      thumbUrl: p.preview_url || p.sample_url || p.file_url,
      tags: typedTags.concat(plainTags),
      author: author,
      publishedAt: publishedAt,
      sourceUrl: 'https://yande.re/post/show/' + p.id
    });
  }
  if (f.sort === 'oldest') {
    items.sort(function (a, b) { return String(a.publishedAt).localeCompare(String(b.publishedAt)); });
  } else if (f.sort === 'newest') {
    items.sort(function (a, b) { return String(b.publishedAt).localeCompare(String(a.publishedAt)); });
  }
  // moebooru 接口不返回总数：后端按"返回满一页即有下一页"渐进估算
  return { items: items.slice(0, limit), hasNext: posts.length >= limit };
}
