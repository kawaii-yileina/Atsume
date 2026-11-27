package com.elaina.search.service.gallery;

import java.net.URI;

import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.content.GalleryDetailVO;

/**
 * 图集详情解析策略从专用到通用依次尝试
 * 新增一种解析方式 = 新增一个实现类 + {@code @Order} 定序，主流程零改动
 *
 * @author elaina
 */
public interface GalleryDetailResolver {

    /**
     * 尝试解析图集详情
     *
     * @param uri     已通过白名单/SSRF 校验的专栏地址
     * @param context 当前执行上下文（脚本执行时透传人机验证收集器）
     * @return 解析结果；不适用或解析失败返回 null（由下一策略兜底）
     */
    GalleryDetailVO resolve(URI uri, SearchContext context);
}
