package com.elaina.search.service.content;

import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.content.GalleryDetailVO;

/**
 * 图集详情服务（A2.3 图集浏览页的后端支撑）
 * 解析链（从专用到通用）：脚本 detail(url) → WordPress 官方接口 → 通用 HTML 解析。
 *
 * @author elaina
 */
public interface GalleryService {

    /**
     * 拉取并解析图集详情
     *
     * @param galleryUrl 专栏页地址（域名须在白名单内，SSRF 防护）
     * @param context    当前执行上下文（脚本 detail 执行时透传）
     */
    GalleryDetailVO getGalleryDetail(String galleryUrl, SearchContext context);
}
