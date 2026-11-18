package com.elaina.search.service.impl.content;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.content.GalleryDetailVO;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.service.content.GalleryService;
import com.elaina.search.service.gallery.GalleryDetailResolver;
import com.elaina.search.utils.http.SsrfUtils;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 图集详情服务实现职责边界：只做"地址安全校验 + 按序委派解析策略 + 空结果兜底"，
 * 不包含具体抓取/解析逻辑。解析链由 {@link GalleryDetailResolver} 策略按 {@code @Order} 组装：
 * 脚本 detail(url)：用户新增/非 WordPress 站点的正解
 *  WordPress 官方接口：内置 WordPress 站点回退
 *   通用 HTML 解析：结构未知站点兜底
 *
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class GalleryServiceImpl implements GalleryService {

    private final ScriptProperties scriptProperties;

    private final ScriptRegistry scriptRegistry;

    /**
     * 详情解析策略（Spring 按 {@code @Order} 注入有序列表，新增策略零改动主流程）
     */
    private final List<GalleryDetailResolver> resolvers;

    @Override
    public GalleryDetailVO getGalleryDetail(String galleryUrl, SearchContext context) {
        URI uri = checkUrl(galleryUrl, context);
        for (GalleryDetailResolver resolver : resolvers) {
            GalleryDetailVO detail = resolver.resolve(uri, context);
            if (detail != null && detail.getItems() != null && !detail.getItems().isEmpty()) {
                return detail;
            }
        }
        throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "图集内容为空或暂不支持该站点");
    }

    /**
     * 地址校验：解析 + SSRF + 白名单（全局 ∪ 可见脚本声明），http 自动升级 https
     */
    private URI checkUrl(String galleryUrl, SearchContext context) {
        if (galleryUrl == null || galleryUrl.isBlank()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "图集地址不能为空");
        }
        URI uri;
        try {
            uri = URI.create(galleryUrl.replace("http://", "https://"));
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "图集地址不合法");
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (host.isBlank()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "图集地址不合法");
        }
        if (!SsrfUtils.isPublicAddress(host)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "图集来源非法（内网/保留地址）");
        }
        if (!isHostAllowed(host, context)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "图集来源不在白名单内");
        }
        return uri;
    }

    /**
     * 主机是否在允许集合内：全局白名单 ∪ 当前用户可见脚本声明的 allowedHosts
     */
    private boolean isHostAllowed(String host, SearchContext context) {
        Set<String> allowed = new LinkedHashSet<>();
        for (String h : scriptProperties.getAllowedHosts()) {
            allowed.add(h.toLowerCase(Locale.ROOT));
        }
        for (ScriptDefinition definition : scriptRegistry.getAccessibleDefinitions(context)) {
            if (definition.meta().getAllowedHosts() != null) {
                for (String h : definition.meta().getAllowedHosts()) {
                    if (h != null && !h.isBlank()) {
                        allowed.add(h.toLowerCase(Locale.ROOT));
                    }
                }
            }
        }
        return allowed.contains(host);
    }
}
