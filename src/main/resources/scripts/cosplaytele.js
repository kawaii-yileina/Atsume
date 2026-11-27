/* atsume-script
{
  "name": "cosplaytele",
  "searchType": "album",
  "displayName": "Cosplay 图集",
  "description": "Cosplay 专栏聚合站（WordPress 官方接口）：搜索返回封面+标题卡片，点开详情页按上传顺序浏览整组图片/视频（视频通常在顶部）",
  "requiresAuth": false,
  "allowedHosts": ["cosplaytele.com"],
  "filters": ["dateFrom", "dateTo", "sort"]
}
*/
var SITE = 'https://cosplaytele.com';
var API = SITE + '/wp-json/wp/v2/posts';

function stripTags(html) {
  return String(html || '')
    .replace(/<[^>]*>/g, '')
    .replace(/&#8211;|&#8212;|&amp;|&quot;|&#038;|&nbsp;/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function featured(post) {
  try {
    var media = post._embedded && post._embedded['wp:featuredmedia'];
    if (media && media.length && media[0].source_url) {
      return media[0].source_url;
    }
  } catch (e) {
    // _embed 缺失时走正文兜底
  }
  if (post.content && post.content.rendered) {
    var m = post.content.rendered.match(
      /https:\/\/cosplaytele\.com\/wp-content\/uploads\/[^\s"'<>]+\.(jpg|jpeg|png|webp)/i);
    if (m) {
      return m[0];
    }
  }
  return '';
}

function search(keyword, page, opts) {
  var perPage = 10;
  if (opts && opts.filters && opts.filters.pageSize) {
    var n = parseInt(opts.filters.pageSize, 10);
    if (n > 0 && n <= 50) perPage = n;
  }
  var f = (opts && opts.filters) || {};
  var order = f.sort === 'oldest' ? 'asc' : 'desc';
  // WordPress 官方 REST API + _embed：一并返回特色图片（封面），结构稳定无反爬
  var url = API + '?search=' + encodeURIComponent(keyword) + '&page=' + page
    + '&per_page=' + perPage + '&_embed=1&orderby=date&order=' + order;
  if (f.dateFrom) {
    url += '&after=' + encodeURIComponent(f.dateFrom + 'T00:00:00');
  }
  if (f.dateTo) {
    url += '&before=' + encodeURIComponent(f.dateTo + 'T23:59:59');
  }
  var resp = JSON.parse(http.get(url));
  if (resp.status !== 200) {
    throw new Error('cosplaytele HTTP ' + resp.status);
  }
  var posts = JSON.parse(resp.body);
  var items = [];
  if (posts && posts.length) {
    for (var i = 0; i < posts.length; i++) {
      var post = posts[i];
      var title = stripTags(post.title && post.title.rendered ? post.title.rendered : '');
      var link = post.link || '';
      if (!link) {
        continue;
      }
      items.push({
        kind: 'gallery',
        title: title || 'cosplay 专栏',
        url: link,
        galleryUrl: link,
        thumbUrl: featured(post),
        tags: [],
        author: '',
        publishedAt: post.date || '',
        sourceUrl: link
      });
    }
  }
  // WordPress REST 通过响应头返回精确总数（X-WP-Total / X-WP-TotalPages）
  var result = { items: items };
  var headers = resp.headers || {};
  var total = parseInt(headers['x-wp-total'], 10);
  var totalPages = parseInt(headers['x-wp-totalpages'], 10);
  if (total >= 0 && !isNaN(total)) {
    result.total = total;
  }
  if (totalPages > 0 && !isNaN(totalPages)) {
    result.totalPages = totalPages;
  }
  return result;
}

function detail(url) {
  var cleaned = String(url || '').split('#')[0].split('?')[0];
  var segs = cleaned.replace(/\/$/, '').split('/');
  var slug = segs[segs.length - 1].replace(/\.(html?|php)$/i, '');
  if (!slug) {
    return { items: [] };
  }
  var resp = JSON.parse(http.get(API + '?slug=' + encodeURIComponent(slug) + '&_embed=1'));
  if (resp.status !== 200) {
    return { items: [] };
  }
  var posts = JSON.parse(resp.body);
  if (!posts || !posts.length) {
    return { items: [] };
  }
  var post = posts[0];
  var title = stripTags(post.title && post.title.rendered ? post.title.rendered : '');
  var html = post.content && post.content.rendered ? post.content.rendered : '';
  var items = [];
  var seen = {};
  // 兼容懒加载属性；图片仅保留 uploads 目录，iframe 视为视频
  var re = /<(img|iframe)\b[^>]*?(?:data-src|data-lazy-src|data-original|src)=["']([^"']+)["']/gi;
  var m;
  while ((m = re.exec(html)) !== null) {
    var tag = m[1].toLowerCase();
    var src = m[2];
    if (!/^https?:/i.test(src)) {
      continue;
    }
    if (tag === 'img') {
      if (src.indexOf('/wp-content/uploads/') < 0) {
        continue;
      }
      if (/blank|placeholder|spinner|1x1|pixel|smiley/i.test(src)) {
        continue;
      }
    }
    if (seen[src]) {
      continue;
    }
    seen[src] = 1;
    items.push({ type: tag === 'iframe' ? 'video' : 'image', url: src });
  }
  return { title: title, cover: featured(post), items: items };
}
