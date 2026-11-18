package com.elaina.search.utils.security;

import org.apache.commons.lang3.StringUtils;

import com.elaina.search.datasource.web.WebResult;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.model.WorkItem;
import com.elaina.search.model.entity.content.Picture;
import com.elaina.search.model.vo.content.PostVO;
import com.elaina.search.model.vo.user.UserVO;

/**
 * 收藏内容键提取器：跨模型统一"内容唯一键"（与前端卡片 content-key 严格对齐）
 * 放在 utils 层以解除 service 对 datasource 模型类的依赖（架构守卫要求）。
 *
 * @author elaina
 */
public final class FavoriteKeyUtils {

    private FavoriteKeyUtils() {
    }

    /**
     * 从任意结果条目提取收藏键；不支持的模型返回 null（调用方跳过）
 * 对齐关系：picture=图片直链 / post=user=站内 id / web=结果 URL /
 * album=illustration=原帖地址（退化直链）。
     */
    public static String extract(Object item) {
        if (item instanceof WebResult webResult) {
            return webResult.url();
        }
        if (item instanceof Picture picture) {
            return picture.getUrl();
        }
        if (item instanceof PostVO postVO) {
            return String.valueOf(postVO.getId());
        }
        if (item instanceof UserVO userVO) {
            return String.valueOf(userVO.getId());
        }
        if (item instanceof GalleryItem galleryItem) {
            return StringUtils.defaultIfBlank(galleryItem.getSourceUrl(), galleryItem.getUrl());
        }
        if (item instanceof WorkItem workItem) {
            return StringUtils.defaultIfBlank(workItem.getSourceUrl(), workItem.getDetailUrl());
        }
        return null;
    }
}
