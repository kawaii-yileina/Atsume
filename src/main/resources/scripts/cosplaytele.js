/* nexus-script
{
  "name": "cosplaytele",
  "searchType": "album",
  "displayName": "Cosplay 图集",
  "description": "Cosplay 专栏聚合站（WordPress 官方接口）：搜索返回封面+标题卡片，点开详情页按上传顺序浏览整组图片/视频（视频通常在顶部）",
  "requiresAuth": false
}
*/
function search(keyword, page, opts) {
  // WordPress 官方 REST API + _embed：一并返回特色图片（封面），结构稳定无反爬
  var url = 'https://cosplaytele.com/wp-json/wp/v2/posts?search='
    + encodeURIComponent(keyword) + '&page=' + page + '&per_page=10&_embed=1';
  var resp = JSON.parse(http.get(url));
  if (resp.status !== 200) {
    throw new Error('cosplaytele HTTP ' + resp.status);
  }
  var posts = JSON.parse(resp.body);
  if (!posts || !posts.length) {
    return { items: [] };
  }
  var items = [];
  for (var i = 0; i < posts.length; i++) {
    var post = posts[i];
    var title = (post.title && post.title.rendered ? post.title.rendered : '')
      .replace(/<[^>]*>/g, '')
      .replace(/&#8211;|&#8212;|&amp;|&quot;|&#038;/g, ' ')
      .trim();
    // 封面优先取特色图（_embed），退化取正文第一张图
    var cover = '';
    try {
      var media = post._embedded && post._embedded['wp:featuredmedia'];
      if (media && media.length && media[0].source_url) {
        cover = media[0].source_url;
      }
    } catch (e) {
      // _embed 缺失时走正文兜底
    }
    if (!cover && post.content && post.content.rendered) {
      var m = post.content.rendered.match(/https:\/\/cosplaytele\.com\/wp-content\/uploads\/[^\s"'<>]+\.(jpg|jpeg|png|webp)/i);
      if (m) {
        cover = m[0];
      }
    }
    var link = post.link || '';
    if (!link) {
      continue;
    }
    items.push({
      kind: 'gallery',
      title: title || 'cosplay 专栏',
      url: link,
      galleryUrl: link,
      thumbUrl: cover,
      tags: [],
      author: '',
      publishedAt: post.date || '',
      sourceUrl: link
    });
  }
  return { items: items };
}
