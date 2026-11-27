/* atsume-script
{
  "name": "mkzhan",
  "searchType": "comic",
  "displayName": "漫客栈",
  "description": "原创漫画搜索、作品详情与章节目录",
  "requiresAuth": false,
  "allowedHosts": ["www.mkzhan.com", "oss.mkzcdn.com", "static.mkzcdn.com"],
  "filters": [],
  "testKeywords": ["帝少的心尖宠", "麒麟臂少女"]
}
*/

var SITE = 'https://www.mkzhan.com';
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
    throw new Error('漫客栈 HTTP ' + response.status);
  }
  return response.body || '';
}

function summaryOf(block) {
  var cidMatch = block.match(/data-cid="(\d+)"/i);
  if (!cidMatch) return null;
  var titleMatch = block.match(/class="comic__title"[^>]*>[\s\S]*?<a[^>]*>([\s\S]*?)<\/a>/i);
  var title = clean(titleMatch ? titleMatch[1] : '');
  if (!title) return null;
  var coverMatch = block.match(/data-src="([^"]+)"/i);
  var featureMatch = block.match(/class="comic-feature"[^>]*>([\s\S]*?)<\/p>/i);
  var updateMatch = block.match(/class="comic-update"[^>]*>([\s\S]*?)<\/p>/i);
  var countMatch = block.match(/class="comic-count"[^>]*>([\s\S]*?)<\/p>/i);
  var latest = clean(updateMatch ? updateMatch[1] : '')
    .replace(/^更至[:：]?\s*/, '')
    .replace(/^更新至\s*/, '');
  return {
    contentType: 'comic',
    title: title,
    originalTitle: '',
    coverUrl: coverMatch ? coverMatch[1] : '',
    description: clean(featureMatch ? featureMatch[1] : ''),
    author: '',
    artist: '',
    tags: [],
    status: '',
    year: null,
    region: '',
    language: 'zh',
    totalUnits: 0,
    latestUnit: latest,
    updatedAt: '',
    sourceUrl: SITE,
    detailUrl: SITE + '/' + cidMatch[1] + '/',
    attributes: {
      comicId: cidMatch[1],
      popularity: clean(countMatch ? countMatch[1] : '')
    }
  };
}

function search(keyword, page, opts) {
  var current = Math.max(1, Number(page) || 1);
  var url = SITE + '/search/?keyword=' + encodeURIComponent(keyword)
    + '&page=' + current;
  var html = fetchPage(url);
  var chunks = html.split('<div class="common-comic-item"');
  var items = [];
  for (var i = 1; i < chunks.length; i++) {
    var summary = summaryOf(chunks[i]);
    if (summary) items.push(summary);
  }
  var countMatch = html.match(/data-count="(\d+)"/i);
  var total = countMatch ? Number(countMatch[1]) : items.length;
  return {
    items: items,
    total: total,
    // 列表页每页最多展示 20 部，总数已知时直接按条数判断还有没有下一页。
    hasNext: total > current * 20
  };
}

function statusOf(html) {
  var chapterTitle = String(html || '').match(/class="de-chapter__title"[^>]*>([\s\S]*?)<\/div>/i);
  var text = clean(chapterTitle ? chapterTitle[1] : '');
  if (/完结|完本/.test(text)) return 'COMPLETED';
  if (/连载/.test(text)) return 'ONGOING';
  return '';
}

function parseChapters(html) {
  var units = [];
  var pattern = /<a[^>]+data-hreflink="([^"]+)"[^>]*>([\s\S]*?)<\/a>/gi;
  var match;
  while ((match = pattern.exec(html)) !== null) {
    var href = match[1].replace(/\s+/g, '');
    var title = clean(match[2]);
    if (!href || !title) continue;
    units.push({
      type: 'CHAPTER',
      index: units.length + 1,
      title: title,
      url: /^https?:\/\//i.test(href) ? href : SITE + href,
      publishedAt: ''
    });
  }
  return units;
}

function detail(url) {
  var match = String(url || '').match(/mkzhan\.com\/(\d+)/i);
  if (!match) throw new Error('无法从地址解析漫画 id');
  var id = match[1];
  var detailUrl = SITE + '/' + id + '/';
  var html = fetchPage(detailUrl);

  var titleMatch = html.match(/class="comic-title[^"]*"[^>]*>([\s\S]*?)<\/p>/i);
  var title = clean(titleMatch ? titleMatch[1] : '');
  if (!title) throw new Error('漫画详情为空');

  var coverMatch = html.match(/class="de-info__cover"[^>]*>[\s\S]*?data-src="([^"]+)"/i);
  var authorBlock = html.match(/class="comic-author"[^>]*>([\s\S]*?)<\/div>/i);
  var authorMatch = (authorBlock ? authorBlock[1] : '')
    .match(/class="name"[^>]*>[\s\S]*?<a[^>]*>([\s\S]*?)<\/a>/i);
  var introMatch = html.match(/class="comic-intro"[^>]*>[\s\S]*?class="intro"[^>]*>([\s\S]*?)<\/p>/i);
  var statusMatch = html.match(/class="comic-status"[^>]*>([\s\S]*?)<\/div>/i);
  var tagMatch = statusMatch ? statusMatch[1].match(/<b>([\s\S]*?)<\/b>/i) : null;
  var tags = tagMatch ? clean(tagMatch[1]).split(/\s+/).filter(function (v) { return v; }) : [];

  var units = parseChapters(html);
  // 漫客栈目录默认倒序（最新在前）；阅读顺序要按正序排列，
  // 最新一话单独记到 latestUnit，避免排序后摘要显示成第一话。
  var latestUnit = units.length > 0 ? units[0].title : '';
  units.reverse();
  for (var i = 0; i < units.length; i++) {
    units[i].index = i + 1;
  }
  return {
    summary: {
      contentType: 'comic',
      title: title,
      originalTitle: '',
      coverUrl: coverMatch ? coverMatch[1] : '',
      description: clean(introMatch ? introMatch[1] : ''),
      author: clean(authorMatch ? authorMatch[1] : ''),
      artist: '',
      tags: tags,
      status: statusOf(html),
      year: null,
      region: '',
      language: 'zh',
      totalUnits: units.length,
      latestUnit: latestUnit,
      updatedAt: '',
      sourceUrl: SITE,
      detailUrl: detailUrl,
      attributes: {
        comicId: id
      }
    },
    units: units,
    // 漫画没有视频资源；章节地址交给客户端的章节列表处理。
    resources: []
  };
}
