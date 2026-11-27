/* atsume-script
{
  "name": "age",
  "searchType": "anime",
  "displayName": "AGE动漫",
  "description": "AGE 番剧搜索与剧集列表",
  "requiresAuth": false,
  "allowedHosts": ["www.agedm.io", "agedm.io", "jx.wuzhoupai.com",
    "*.ffzy-plays.com", "*.rrcdnbf5.com", "*.bfvvs.com", "*.cdnlz14.com",
    "*.wlcdn88.com"],
  "challengeIgnoreSelectors": ["#loginForm", "input[name=form-captcha]"],
  "filters": [],
  "testKeywords": ["葬送的芙莉莲", "海贼王"]
}
*/

var SITE = 'https://www.agedm.io';

function decode(value) {
  return String(value || '')
    .replace(/&nbsp;/g, ' ')
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&#39;/g, "'");
}

function text(value) {
  return decode(String(value || '').replace(/<[^>]+>/g, ' '))
    .replace(/\s+/g, ' ').trim();
}

function absolute(href) {
  if (!href) return '';
  var url = /^https?:\/\//i.test(href) ? href : SITE + (href.startsWith('/') ? href : '/' + href);
  if (/^http:\/\/(www\.)?agedm\.io/i.test(url)) {
    url = url.replace(/^http:/i, 'https:');
  }
  return url;
}

function fetchPage(url) {
  var response = JSON.parse(http.get(url, {
    'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      + '(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36',
    'Accept': 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8',
    'Accept-Language': 'zh-CN,zh;q=0.9,en;q=0.8',
    'Referer': SITE + '/'
  }));
  if (Number(response.status) !== 200) {
    throw new Error('AGE HTTP ' + response.status);
  }
  return response.body || '';
}

function search(keyword, page, opts) {
  var html = fetchPage(SITE + '/search?query=' + encodeURIComponent(keyword));
  var items = [];
  var seen = {};
  var link = /<a\b[^>]*href="([^"]+)"[^>]*>([\s\S]*?)<\/a>/gi;
  var match;
  while ((match = link.exec(html)) !== null) {
    var href = absolute(match[1]);
    var title = text(match[2]);
    if (!title || !/\/detail\//i.test(href) || seen[href]) continue;
    seen[href] = true;
    items.push({
      contentType: 'anime',
      title: title,
      detailUrl: href,
      sourceUrl: SITE,
      status: '',
      tags: []
    });
    if (items.length >= 20) break;
  }
  return { items: items, total: items.length, hasNext: false };
}

function resolvePlay(html) {
  var iframeMatch = html.match(/<iframe[^>]+src="([^"]+)"/i);
  if (!iframeMatch) return '';
  var player = fetchPage(decode(iframeMatch[1]));
  var mediaMatch = player.match(/var\s+Vurl\s*=\s*['"]([^'"]+)['"]/i);
  if (!mediaMatch) return '';
  var media = decode(mediaMatch[1]);
  return /^https?:\/\//i.test(media) ? media : '';
}

function playDetail(url, html) {
  // 播放页里第一个 h1 是登录弹窗的“登录 注册”，标题必须优先取 <title>，
  // 再去掉站点后缀，否则详情摘要会变成登录框文字。
  var titleMatch = html.match(/<title[^>]*>([\s\S]*?)<\/title>/i)
    || html.match(/<h1[^>]*>([\s\S]*?)<\/h1>/i);
  var title = text(titleMatch ? titleMatch[1] : '')
    .replace(/\s*-\s*在线播放.*$/i, '')
    .replace(/\s*-\s*AGE动漫\s*$/i, '');
  var media = resolvePlay(html);
  var episodeMatch = url.match(/\/play\/\d+\/\d+\/(\d+)/i);
  var index = episodeMatch ? Number(episodeMatch[1]) : 1;
  var units = media ? [{
    type: 'EPISODE',
    index: index,
    title: '第' + index + '集',
    url: media
  }] : [];
  return {
    summary: {
      contentType: 'anime',
      title: title || 'AGE 作品',
      sourceUrl: url,
      detailUrl: url,
      totalUnits: units.length,
      latestUnit: units.length ? units[0].title : '',
      status: ''
    },
    units: units,
    resources: media ? [{ kind: 'WATCH', url: media, official: false }] : []
  };
}

function detail(url) {
  var html = fetchPage(url);
  if (/\/play\//i.test(url)) {
    return playDetail(url, html);
  }
  var titleMatch = html.match(/<title[^>]*>([\s\S]*?)<\/title>/i)
    || html.match(/<h1[^>]*>([\s\S]*?)<\/h1>/i);
  var title = text(titleMatch ? titleMatch[1] : '')
    .replace(/\s*-\s*AGE动漫\s*$/i, '');
  var coverMatch = html.match(/<meta[^>]+property="og:image"[^>]+content="([^"]+)"/i)
    || html.match(/<img[^>]+class="[^"]*cover[^"]*"[^>]+src="([^"]+)"/i);
  var summaryMatch = html.match(/<meta[^>]+name="description"[^>]+content="([^"]*)"/i);
  var units = [];
  var seen = {};
  var seenEpisode = {};
  var link = /<a\b[^>]*href="([^"]+)"[^>]*>([\s\S]*?)<\/a>/gi;
  var match;
  while ((match = link.exec(html)) !== null) {
    var href = absolute(match[1]);
    var label = text(match[2]);
    if (!label || seen[href] || /\/detail\//i.test(href)) continue;
    if (!/\/play\/|\/watch\//i.test(href)) {
      continue;
    }
    // AGE 的播放页按线路区分：第 1 线路走 /vip/ 播放器，视频地址由 WASM 加密，
    // 后端脚本拿不到直链；第 2 条起走 /m3u8/ 播放器，Vurl 就是 m3u8。
    // 这里过滤掉第 1 线路，并按集数去重，避免同一集在选源弹窗里重复出现 6 次。
    var playMatch = href.match(/\/play\/\d+\/(\d+)\/(\d+)/i);
    if (playMatch) {
      var line = Number(playMatch[1]);
      var episode = Number(playMatch[2]);
      if (line <= 1 || seenEpisode[episode]) {
        continue;
      }
      seenEpisode[episode] = true;
      seen[href] = true;
      units.push({
        type: 'EPISODE',
        index: episode,
        title: label,
        url: href
      });
      continue;
    }
    seen[href] = true;
    units.push({
      type: 'EPISODE',
      index: units.length + 1,
      title: label,
      url: href
    });
  }
  return {
    summary: {
      contentType: 'anime',
      title: title || 'AGE 作品',
      coverUrl: coverMatch ? absolute(coverMatch[1]) : '',
      description: summaryMatch ? text(summaryMatch[1]) : '',
      sourceUrl: url,
      detailUrl: url,
      totalUnits: units.length,
      latestUnit: units.length ? units[units.length - 1].title : '',
      status: ''
    },
    units: units,
    resources: []
  };
}
