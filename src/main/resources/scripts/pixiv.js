/* atsume-script
{
  "name": "pixiv",
  "searchType": "illustration",
  "displayName": "Pixiv 插画",
  "description": "Pixiv 官方 ajax 接口，适合找高质量原创作画；匿名访问可能被限流（HTTP 403），用户提供登录 Cookie 后可用，拒绝提供时请改用其他源",
  "requiresAuth": true,
  "allowedHosts": ["www.pixiv.net", "i.pximg.net"],
  "imageProxyHosts": ["i.pximg.net=www.pixiv.net"],
  "filters": ["tagsInclude", "tagsExclude", "author", "dateFrom", "dateTo", "mediaType", "sort"]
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
  if (f.mediaType && f.mediaType !== 'image') {
    return { items: [] };
  }
  var order = 'date_d';
  if (f.sort === 'oldest') order = 'date';
  else if (f.sort === 'popular') order = 'popular_d';

  var word = encodeURIComponent(keyword);
  var url = 'https://www.pixiv.net/ajax/search/artworks/' + word
    + '?word=' + word + '&order=' + order + '&mode=safe&p=' + page
    + '&s_mode=s_tag&type=all&lang=zh';
  var headers = {
    // Pixiv 要求 Referer/UA 匹配站点，否则可能 403
    'Referer': 'https://www.pixiv.net/',
    'Accept': 'application/json'
  };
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
  var include = f.tagsInclude || [];
  var exclude = f.tagsExclude || [];
  var items = [];
  for (var i = 0; i < data.length; i++) {
    var d = data[i];
    if (!d.id) {
      continue;
    }
    var tags = (d.tags || []).slice(0, 10);
    if (d.userName) {
      tags.push('artist:' + d.userName);
    }
    var lowered = tags.map(function (t) { return String(t).toLowerCase(); });
    if (!hasAll(lowered, include) || !hasAny(lowered, exclude)) continue;
    if (f.author && String(d.userName || '').toLowerCase().indexOf(String(f.author).toLowerCase()) < 0) continue;
    if (!inDateRange(d.publishDate, f.dateFrom, f.dateTo)) continue;
    items.push({
      kind: 'gallery',
      title: d.title || ('pixiv #' + d.id),
      url: 'https://www.pixiv.net/artworks/' + d.id,
      thumbUrl: d.url || '',
      galleryUrl: 'https://www.pixiv.net/artworks/' + d.id,
      tags: tags,
      author: d.userName || '',
      publishedAt: d.publishDate || '',
      sourceUrl: 'https://www.pixiv.net/artworks/' + d.id
    });
  }
  var result = { items: items };
  if (typeof total === 'number' && total >= 0) {
    result.total = total;
  }
  return result;
}

// 作品详情：pixiv 可能为单图/多图/漫画，统一返回全部页图
// 登录 Cookie 由凭据库自动注入（host=www.pixiv.net）；匿名时部分作品可能 403
function detail(url, opts) {
  var m = String(url || '').match(/artworks\/(\d+)/);
  if (!m) {
    m = String(url || '').match(/illust_id=(\d+)/);
  }
  if (!m) {
    throw new Error('无法从地址解析 pixiv 作品 id: ' + url);
  }
  var id = m[1];
  var headers = {
    'Referer': 'https://www.pixiv.net/',
    'Accept': 'application/json'
  };
  var info = httpGetJson('https://www.pixiv.net/ajax/illust/' + id + '?lang=zh', headers);
  var body = info.body || {};
  var title = body.title || ('pixiv #' + id);
  var pageCount = Number(body.pageCount) || 1;
  var pagesBody = [];
  try {
    var pages = httpGetJson('https://www.pixiv.net/ajax/illust/' + id + '/pages?lang=zh', headers);
    pagesBody = (pages.body || []);
  } catch (e) {
    // pages 接口失败时若无原图地址则报错，由上层回退通用解析
    if (!body.originalImageUrl) throw e;
  }
  if (!pagesBody.length && body.originalImageUrl) {
    pagesBody = [{ urls: { original: body.originalImageUrl, regular: body.originalImageUrl } }];
  }
  var items = [];
  for (var i = 0; i < pagesBody.length; i++) {
    var u = (pagesBody[i].urls && (pagesBody[i].urls.original || pagesBody[i].urls.regular)) || '';
    if (!u) continue;
    items.push({ type: 'image', url: u });
  }
  if (!items.length) {
    throw new Error('pixiv 未返回任何图片页');
  }
  var metaParts = [];
  if (pageCount > 1) metaParts.push(pageCount + ' 页');
  if (body.userName) metaParts.push(body.userName);
  return {
    title: title + (metaParts.length ? '（' + metaParts.join(' · ') + '）' : ''),
    cover: '',
    sourceUrl: 'https://www.pixiv.net/artworks/' + id,
    detailUrl: 'https://www.pixiv.net/artworks/' + id,
    bookmarkCount: Number(body.bookmarkCount) || 0,
    viewCount: Number(body.viewCount) || 0,
    items: items
  };
}

function httpGetJson(url, headers) {
  var res = JSON.parse(http.get(url, headers || {}));
  if (res.status !== 200) {
    throw new Error('pixiv HTTP ' + res.status + '（可能需要登录 Cookie）');
  }
  var body = JSON.parse(res.body);
  if (!body || body.error) {
    throw new Error('pixiv 接口返回错误：' + ((body && body.message) || 'unknown'));
  }
  return body;
}
