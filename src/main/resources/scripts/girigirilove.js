/* atsume-script
{
  "name": "girigirilove",
  "searchType": "anime",
  "displayName": "GiriGiriLove",
  "description": "番剧搜索、剧集列表与直链播放",
  "requiresAuth": false,
  "allowedHosts": ["*.girigirilove.com"],
  "filters": [],
  "testKeywords": ["葬送的芙莉莲", "海贼王"]
}
*/

var API_LIST = 'https://m3u8.girigirilove.com/api.php/Vod/get_list';
var API_DETAIL = 'https://m3u8.girigirilove.com/api.php/Vod/get_detail';
var SITE = 'https://ani.girigirilove.com';
var API_HEADERS = {
  'Accept': 'application/json, text/plain, */*',
  'Referer': SITE + '/',
  'Origin': SITE
};

function decodeEntities(value) {
  return value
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
  if (value === null || value === undefined) return '';
  // 站名里带 &#039; 这类实体，直接展示会露出原始字符，这里先反转义再去标签
  return decodeEntities(String(value)).replace(/<[^>]*>/g, ' ').replace(/\s+/g, ' ').trim();
}

function safeHttp(value) {
  var text = clean(value);
  return /^https?:\/\//i.test(text) ? text : '';
}

function coverOf(info) {
  var cover = clean(info.vod_pic);
  if (/^https?:\/\//i.test(cover)) return cover;
  return cover ? 'https://jpg.girigirilove.com/' + cover.replace(/^\/+/, '') : '';
}

function tagsOf(info) {
  var raw = clean(info.vod_class) || clean(info.vod_tag);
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

function detailUrlOf(info) {
  return SITE + '/detail/' + encodeURIComponent(String(info.vod_id));
}

function summaryOf(info) {
  return {
    contentType: 'anime',
    title: clean(info.vod_name),
    originalTitle: clean(info.vod_sub),
    coverUrl: coverOf(info),
    description: clean(info.vod_blurb),
    author: clean(info.vod_director) || clean(info.vod_actor),
    artist: '',
    tags: tagsOf(info),
    status: statusOf(info),
    year: Number(info.vod_year) || null,
    region: clean(info.vod_area),
    language: clean(info.vod_lang),
    totalUnits: 0,
    latestUnit: '',
    updatedAt: clean(info.vod_pubdate) || clean(info.vod_time),
    sourceUrl: SITE,
    detailUrl: detailUrlOf(info),
    attributes: {
      actor: clean(info.vod_actor),
      score: clean(info.vod_score),
      remarks: clean(info.vod_remarks),
      director: clean(info.vod_director)
    }
  };
}

function parseEpisodes(info) {
  var roads = String(info.vod_play_from || '').split('$$$');
  var roadUrls = String(info.vod_play_url || '').split('$$$');
  var units = [];
  for (var roadIndex = 0; roadIndex < roadUrls.length; roadIndex++) {
    var entries = String(roadUrls[roadIndex] || '').split('#');
    var roadUnits = [];
    for (var i = 0; i < entries.length; i++) {
      var entry = entries[i];
      if (!entry) continue;
      var split = entry.indexOf('$');
      var name = split >= 0 ? entry.substring(0, split) : '';
      var playUrl = split >= 0 ? entry.substring(split + 1) : entry;
      if (!/^https?:\/\//i.test(playUrl)) continue;
      roadUnits.push({
        type: 'EPISODE',
        index: roadUnits.length + 1,
        title: name || ('第' + (roadUnits.length + 1) + '集'),
        url: playUrl,
        publishedAt: '',
        parentIndex: roadIndex + 1
      });
    }
    if (roadUnits.length > units.length) {
      units = roadUnits;
    }
  }
  return units;
}

function search(keyword, page, opts) {
  var pageSize = 20;
  if (opts && opts.filters && Number(opts.filters.pageSize) > 0) {
    pageSize = Math.min(24, Number(opts.filters.pageSize));
  }
  var offset = (Math.max(1, Number(page)) - 1) * pageSize;
  var url = API_LIST + '?vod_name=' + encodeURIComponent(keyword)
    + '&offset=' + offset + '&limit=' + pageSize;
  var response = JSON.parse(http.get(url, API_HEADERS));
  if (Number(response.status) !== 200) {
    throw new Error('girigirilove HTTP ' + response.status);
  }
  var payload = JSON.parse(response.body);
  var info = payload && payload.info ? payload.info : {};
  var rows = info.rows || [];
  var items = rows.map(function (row) {
    var summary = summaryOf(row);
    var remarks = clean(row.vod_remarks);
    summary.latestUnit = remarks;
    summary.attributes.remarks = remarks;
    return summary;
  });
  var total = Number(info.total) || 0;
  return {
    items: items,
    total: total,
    hasNext: offset + rows.length < total
  };
}

function detail(url) {
  var match = String(url).match(/(\d+)(?:\D*)$/);
  if (!match) throw new Error('无法从地址解析番剧 id');
  var response = JSON.parse(http.get(API_DETAIL + '?vod_id='
    + encodeURIComponent(match[1]), API_HEADERS));
  if (Number(response.status) !== 200) {
    throw new Error('girigirilove HTTP ' + response.status);
  }
  var payload = JSON.parse(response.body);
  var info = payload && payload.info ? payload.info : null;
  if (!info) throw new Error('番剧详情为空');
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
      language: clean(info.vod_lang) || 'ja',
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
