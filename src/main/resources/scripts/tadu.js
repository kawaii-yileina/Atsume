/* atsume-script
{
  "name": "tadu",
  "searchType": "novel",
  "displayName": "塔读文学",
  "description": "小说搜索、书籍详情与章节目录",
  "requiresAuth": false,
  "allowedHosts": ["www.tadu.com", "media3.tadu.com", "media7.tadu.com"],
  "filters": [],
  "testKeywords": ["斗破苍穹", "诡秘之主"]
}
*/

var SITE = 'https://www.tadu.com';
var HEADERS = {
  'Accept': 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8',
  'Accept-Language': 'zh-CN,zh;q=0.9,en;q=0.8',
  'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
    + '(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36',
  'Referer': SITE + '/'
};

function decode(value) {
  return String(value || '')
    .replace(/&#(\d+);/g, function (_, code) { return String.fromCharCode(Number(code)); })
    .replace(/&#x([0-9a-f]+);/gi, function (_, code) { return String.fromCharCode(parseInt(code, 16)); })
    .replace(/&nbsp;/g, ' ')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&#39;|&apos;/g, "'")
    .replace(/&amp;/g, '&');
}

function clean(value) {
  return decode(String(value || '').replace(/<[^>]*>/g, ' '))
    .replace(/\s+/g, ' ').trim();
}

function fetchPage(url) {
  var response = JSON.parse(http.get(url, HEADERS));
  if (Number(response.status) !== 200) {
    throw new Error('塔读文学 HTTP ' + response.status);
  }
  return response.body || '';
}

function meta(html, property) {
  var pattern = new RegExp(
    '<meta[^>]+(?:property|name)="' + property + '"[^>]+content="([^"]*)"', 'i');
  var match = String(html || '').match(pattern);
  return match ? clean(match[1]) : '';
}

function statusOf(text) {
  if (/完结|完本/.test(text)) return 'COMPLETED';
  if (/连载/.test(text)) return 'ONGOING';
  return '';
}

function summaryOf(html, detailUrl, id) {
  var description = meta(html, 'og:description') || meta(html, 'description');
  description = description.replace(/^简介[:：]\s*/, '');
  var category = meta(html, 'og:novel:category');
  var latest = meta(html, 'og:novel:latest_chapter_name');
  var summary = {
    contentType: 'novel',
    title: meta(html, 'og:novel:book_name'),
    originalTitle: '',
    coverUrl: meta(html, 'og:image'),
    description: description,
    author: meta(html, 'og:novel:author'),
    artist: '',
    tags: category ? category.split(/[,，\s]+/).filter(function (v) { return v; }) : [],
    status: statusOf(meta(html, 'og:novel:status')),
    year: null,
    region: '',
    language: 'zh',
    totalUnits: 0,
    latestUnit: latest,
    updatedAt: '',
    sourceUrl: SITE,
    detailUrl: detailUrl,
    attributes: {
      category: category,
      bookId: id
    }
  };
  return summary;
}

function summarize(block) {
  var hrefMatch = block.match(/href="(\/book\/(\d+)\/?)"/i);
  if (!hrefMatch) return null;
  var id = hrefMatch[2];
  var titleMatch = block.match(/class="bookNm"[^>]*>([\s\S]*?)<\/a>/i);
  var title = clean(titleMatch ? titleMatch[1] : '');
  if (!title) return null;
  var introMatch = block.match(/class="bookIntro"[^>]*>([\s\S]*?)<\/a>/i);
  var coverMatch = block.match(/data-src="([^"]+)"/i);
  var authorMatch = block.match(/class="authorNm"[^>]*>([\s\S]*?)<\/a>/i);
  var conditionMatch = block.match(/class="condition"[^>]*>([\s\S]*?)<\/div>/i);
  var condition = conditionMatch ? conditionMatch[1] : '';
  var spans = [];
  var spanPattern = /<span[^>]*>([\s\S]*?)<\/span>/gi;
  var spanMatch;
  while ((spanMatch = spanPattern.exec(condition)) !== null) {
    var value = clean(spanMatch[1]);
    if (value) spans.push(value);
  }
  var statusText = spans.length ? spans[spans.length - 1] : '';
  return {
    contentType: 'novel',
    title: title,
    originalTitle: '',
    coverUrl: coverMatch ? coverMatch[1] : '',
    description: clean(introMatch ? introMatch[1] : ''),
    author: clean(authorMatch ? authorMatch[1] : ''),
    artist: '',
    tags: spans.length > 0 && !/字|万/.test(spans[0]) ? [spans[0]] : [],
    status: statusOf(statusText),
    year: null,
    region: '',
    language: 'zh',
    totalUnits: 0,
    latestUnit: '',
    updatedAt: '',
    sourceUrl: SITE,
    detailUrl: SITE + '/book/' + id + '/',
    attributes: {
      category: spans.length ? spans[0] : '',
      bookId: id
    }
  };
}

function search(keyword, page, opts) {
  var pageSize = 30;
  if (opts && opts.filters && Number(opts.filters.pageSize) > 0) {
    pageSize = Math.min(30, Math.max(1, Number(opts.filters.pageSize)));
  }
  var current = Math.max(1, Number(page) || 1);
  var url = SITE + '/search?query=' + encodeURIComponent(keyword)
    + '&pageSize=' + pageSize + '&pageNum=' + current;
  var html = fetchPage(url);
  var chunks = html.split('<li class="lastLine">');
  var items = [];
  for (var i = 1; i < chunks.length; i++) {
    var summary = summarize(chunks[i]);
    if (summary) items.push(summary);
  }
  // 翻页链接里带 pageNum，取最大值算出总页数，前端分页器才有明确的总数。
  var maxPage = current;
  var pagePattern = /[?&]pageNum=(\d+)/gi;
  var pageMatch;
  while ((pageMatch = pagePattern.exec(html)) !== null) {
    var value = Number(pageMatch[1]);
    if (value > maxPage) maxPage = value;
  }
  return {
    items: items,
    total: maxPage > current ? maxPage * pageSize : (current - 1) * pageSize + items.length,
    hasNext: maxPage > current
  };
}

function parseChapters(catalogHtml) {
  var units = [];
  var pattern = /<a\b[^>]*href="\s*(\/book\/\d+\/\d+\/)\s*"[^>]*>([\s\S]*?)<\/a>/gi;
  var match;
  while ((match = pattern.exec(catalogHtml)) !== null) {
    var href = match[1].trim();
    var title = clean(match[2]);
    if (!title || /查看全部章节/.test(title)) continue;
    units.push({
      type: 'CHAPTER',
      index: units.length + 1,
      title: title,
      url: SITE + href,
      publishedAt: ''
    });
  }
  return units;
}

function detail(url) {
  var match = String(url || '').match(/\/book\/(\d+)/i);
  if (!match) throw new Error('无法从地址解析小说 id');
  var id = match[1];
  var detailUrl = SITE + '/book/' + id + '/';
  var html = fetchPage(detailUrl);
  var summary = summaryOf(html, detailUrl, id);
  if (!summary.title) throw new Error('小说详情为空');

  var catalog = fetchPage(SITE + '/book/catalogue/' + id);
  var units = parseChapters(catalog);
  summary.totalUnits = units.length;
  if (units.length > 0 && !summary.latestUnit) {
    summary.latestUnit = units[units.length - 1].title;
  }
  return {
    summary: summary,
    units: units,
    // 小说没有视频资源；章节地址交给客户端的章节列表处理。
    resources: []
  };
}
