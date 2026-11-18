package com.elaina.search.service.gallery;

import java.net.URI;
import java.util.List;

import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.content.GalleryDetailVO;

import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 通用 HTML 解析策略（最后兜底）：抓取页面并按文档顺序提取 img/iframe
 * 页面结构未知（既无脚本 detail、也非 WordPress）时使用；过滤占位图/图标/头像。
 *
 * @author elaina
 */
@Component
@Order(3)
@RequiredArgsConstructor
public class GenericHtmlDetailResolver implements GalleryDetailResolver {

    private final GalleryHttpFetcher fetcher;

    @Override
    public GalleryDetailVO resolve(URI uri, SearchContext context) {
        String html = fetcher.fetchQuiet(uri.toString());
        if (html == null) {
            return null;
        }
        List<GalleryDetailVO.MediaItem> items = GalleryHtmlParser.parseGenericMedia(html);
        if (items.isEmpty()) {
            return null;
        }
        String title = GalleryHtmlParser.extractHtmlTitle(html);
        return GalleryDetailVO.builder()
                .title(title == null || title.isBlank() ? GalleryHtmlParser.fallbackTitle(uri) : title)
                .cover(items.get(0).getUrl())
                .total(items.size())
                .items(items)
                .build();
    }
}
