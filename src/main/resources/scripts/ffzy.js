/* atsume-script
{
  "name": "ffzy",
  "searchType": "drama",
  "displayName": "非凡资源",
  "description": "影视聚合源：电影、电视剧、短剧搜索与 m3u8 剧集",
  "requiresAuth": false,
  "allowedHosts": ["cj.ffzyapi.com", "pic.feifeixiang.com",
    "*.ffzy-online.com", "*.ffzy-online1.com", "*.ffzy-online2.com",
    "*.ffzy-online3.com", "*.ffzy-online5.com", "*.ffzy-online6.com",
    "*.ffzy-play.com", "*.ffzy-play2.com", "*.ffzy-play5.com",
    "*.ffzy-play6.com", "*.ffzy-play9.com",
    "*.ffzy-plays.com", "*.ffzy-plays50.com", "*.ffzy-bofang.com",
    "*.ffzyread2.com", "*.feifei-play.com", "*.feifei-kan.com"],
  "filters": [],
  "testKeywords": ["庆余年", "流浪地球"]
}
*/

var API = 'https://cj.ffzyapi.com/api.php/provide/vod/';
var SITE = 'https://cj.ffzyapi.com';
var HEADERS = {
  'Accept': 'application/json, text/plain, */*',
  'Accept-Language': 'zh-CN,zh;q=0.9,en;q=0.8',
  'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
    + '(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36'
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

function absolute(value) {
  var url = clean(value);
  if (!url) return '';
  if (/^https?:\/\//i.test(url)) return url;
  return url.charAt(0) === '/' ? SITE + url : SITE + '/' + url;
}

function tagsOf(info) {
  var raw = clean(info.vod_class);
  if (!raw) return [];
  return raw.split(/[,，]/).map(function (item) { return item.trim(); })
    .filter(function (item) { return item.length > 0; }).slice(0, 10);
}

function statusOf(info) {
  if (info.vod_isend === undefined || info.vod_isend === null || info.vod_isend === '') {
    return '';
  }
  return Number(info.vod_isend) === 1 ? 'COMPLETED' : 'ONGOING';
}

/**
 * 资源站同时收录动漫和综艺；影视类型只保留电影、电视剧、短剧和纪录片，
 * 避免“影视”页里混进番剧和综艺。
 */
function isDramaType(typeName) {
  var name = clean(typeName);
  if (!name) return true;
  if (/动漫|综艺|体育|游戏|资讯|直播/.test(name)) return false;
  return true;
}

function summaryOf(info) {
  var id = String(info.vod_id || '');
  return {
    contentType: 'drama',
    title: clean(info.vod_name),
    originalTitle: clean(info.vod_sub),
    coverUrl: absolute(info.vod_pic),
    description: clean(info.vod_blurb) || clean(info.vod_content),
    author: clean(info.vod_director) || clean(info.vod_actor),
    artist: '',
    tags: tagsOf(info),
    status: statusOf(info),
    year: Number(info.vod_year) || null,
    region: clean(info.vod_area),
    language: clean(info.vod_lang),
    totalUnits: Number(info.vod_total) || 0,
    latestUnit: clean(info.vod_remarks),
    updatedAt: clean(info.vod_time) || clean(info.vod_pubdate),
    sourceUrl: SITE,
    detailUrl: API + '?ac=detail&ids=' + encodeURIComponent(id),
    attributes: {
      score: clean(info.vod_score) || clean(info.vod_douban_score),
      remarks: clean(info.vod_remarks),
      typeName: clean(info.type_name),
      director: clean(info.vod_director),
      actor: clean(info.vod_actor),
      doubanId: clean(info.vod_douban_id)
    }
  };
}

function fetchJson(url) {
  var response = JSON.parse(http.get(url, HEADERS));
  if (Number(response.status) !== 200) {
    throw new Error('非凡资源 HTTP ' + response.status);
  }
  var payload = JSON.parse(response.body || '{}');
  if (!payload || !Array.isArray(payload.list)) {
    throw new Error('非凡资源返回格式异常');
  }
  return payload;
}

function search(keyword, page, opts) {
  var pageSize = 20;
  if (opts && opts.filters && Number(opts.filters.pageSize) > 0) {
    pageSize = Math.min(30, Math.max(1, Number(opts.filters.pageSize)));
  }
  var current = Math.max(1, Number(page) || 1);
  var url = API + '?ac=detail&wd=' + encodeURIComponent(keyword)
    + '&pg=' + current + '&pagesize=' + pageSize;
  var payload = fetchJson(url);
  var items = [];
  for (var i = 0; i < payload.list.length; i++) {
    var row = payload.list[i];
    if (!row || !clean(row.vod_name) || !isDramaType(row.type_name)) continue;
    items.push(summaryOf(row));
  }
  var total = Number(payload.total) || 0;
  return {
    items: items,
    total: total,
    hasNext: total > current * pageSize
  };
}

/**
 * 从多线路里挑一条 m3u8 线路。资源站的 feifan 线路是网页分享页，
 * ffm3u8 线路才是播放器能直接拉的切片地址。
 */
function bestPlayRoad(info) {
  var froms = String(info.vod_play_from || '').split('$$$');
  var urls = String(info.vod_play_url || '').split('$$$');
  var best = '';
  var bestScore = -1;
  for (var i = 0; i < urls.length; i++) {
    var road = String(urls[i] || '');
    if (!road) continue;
    var score = road.split('#').length;
    if (/m3u8/i.test(froms[i] || '') || /\.m3u8/i.test(road)) score += 100;
    if (score > bestScore) {
      bestScore = score;
      best = road;
    }
  }
  return best;
}

function parseEpisodes(info) {
  var road = bestPlayRoad(info);
  if (!road) return [];
  var entries = road.split('#');
  var units = [];
  for (var i = 0; i < entries.length; i++) {
    var entry = entries[i];
    if (!entry) continue;
    var split = entry.indexOf('$');
    var name = split >= 0 ? entry.substring(0, split) : '';
    var playUrl = split >= 0 ? entry.substring(split + 1) : entry;
    playUrl = clean(playUrl);
    // 有些条目是 share/ 网页或解析页，播放器无法直接消费，直接跳过。
    if (!/^https?:\/\//i.test(playUrl)) continue;
    if (!/\.(m3u8|mp4)(\?|$)/i.test(playUrl)) continue;
    units.push({
      type: 'EPISODE',
      index: units.length + 1,
      title: clean(name) || ('第' + (units.length + 1) + '集'),
      url: playUrl,
      publishedAt: ''
    });
  }
  return units;
}

function detail(url) {
  var text = String(url || '');
  var match = text.match(/[?&]ids=(\d+)/i);
  if (!match) {
    match = text.match(/(\d+)(?:\D*)$/);
  }
  if (!match) throw new Error('无法从地址解析影视 id');
  var payload = fetchJson(API + '?ac=detail&ids=' + encodeURIComponent(match[1]));
  var info = payload.list && payload.list.length ? payload.list[0] : null;
  if (!info) throw new Error('影视详情为空');
  var summary = summaryOf(info);
  var units = parseEpisodes(info);
  summary.totalUnits = units.length;
  if (units.length > 0) {
    summary.latestUnit = units[units.length - 1].title;
  }
  var resources = [];
  if (units.length > 0) {
    resources.push({
      kind: 'WATCH',
      url: units[0].url,
      language: clean(info.vod_lang),
      quality: '',
      official: false
    });
  }
  return {
    summary: summary,
    units: units,
    resources: resources
  };
}
