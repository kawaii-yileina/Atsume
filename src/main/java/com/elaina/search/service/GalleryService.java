package com.elaina.search.service;

import com.elaina.search.model.vo.GalleryDetailVO;

/**
 * 图集详情服务（A2.3 图集浏览页的后端支撑）
 * <p>爬取规则已经站点实证（不靠猜测）：</p>
 * <ul>
 *   <li>专栏详情经 WordPress 官方接口 wp-json 按 slug 获取（结构稳定、无反爬）</li>
 *   <li>图片 = content.rendered 内 img 标签，按上传顺序排列</li>
 *   <li>视频 = content.rendered 内 iframe 嵌入（cossora.stream/embed/...），实证位于图片之前</li>
 * </ul>
 *
 * @author elaina
 */
public interface GalleryService {

    /**
     * 拉取并解析图集详情
     *
     * @param galleryUrl 专栏页地址（域名须在脚本白名单内，SSRF 防护）
     */
    GalleryDetailVO getGalleryDetail(String galleryUrl);
}
