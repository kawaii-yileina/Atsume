package com.elaina.search.service.gallery;

import java.net.URI;
import java.util.List;

import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.content.GalleryDetailVO;
import com.elaina.search.utils.text.JsonUtils;
import com.elaina.search.utils.http.NetUtils;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * WordPress 官方接口策略（A2.3）：wp-json 按 slug 取结构化内容后解析媒体
 * 内置 cosplaytele 等 WordPress 站点的回退；结构不匹配时返回 null 交给通用策略。
 *
 * @author elaina
 */
@Component
@Order(2)
@RequiredArgsConstructor
@Slf4j
public class WordPressDetailResolver implements GalleryDetailResolver {

    private final GalleryHttpFetcher fetcher;

    @Override
    public GalleryDetailVO resolve(URI uri, SearchContext context) {
        try {
            String slug = GalleryHtmlParser.extractSlug(uri.toString());
            String api = uri.getScheme() + "://" + uri.getHost()
                    + "/wp-json/wp/v2/posts?slug=" + slug + "&_embed=1";
            String body = fetcher.fetchQuiet(api);
            if (body == null) {
                return null;
            }
            JsonNode posts = JsonUtils.readTree(body);
            if (!posts.isArray() || posts.isEmpty()) {
                return null;
            }
            JsonNode post = posts.get(0);
            String rawTitle = post.path("title").path("rendered").asText("");
            String title = Jsoup.parse(rawTitle).text();
            String cover = post.path("_embedded").path("wp:featuredmedia")
                    .path(0).path("source_url").asText("");
            String rendered = post.path("content").path("rendered").asText("");
            List<GalleryDetailVO.MediaItem> items = GalleryHtmlParser.parseWordPressMedia(rendered);
            if (items.isEmpty()) {
                return null;
            }
            return GalleryDetailVO.builder()
                    .title(title == null || title.isBlank() ? GalleryHtmlParser.fallbackTitle(uri) : title)
                    .cover(cover)
                    .total(items.size())
                    .items(items)
                    .build();
        } catch (RuntimeException e) {
            log.debug("wordpress detail fallback failed, url={}, reason={}",
                    NetUtils.maskUrl(uri.toString()), e.getMessage());
            return null;
        }
    }
}
