package com.elaina.search.model.vo;

import java.io.Serializable;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 图集详情（A2.3）：专栏内页的按序媒体列表
 * <p>媒体顺序即站点上传顺序：视频（iframe 嵌入）实证位于图片之前，顺序保持原样返回。</p>
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GalleryDetailVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 专栏标题（已去除 HTML 标签与实体）
     */
    private String title;

    /**
     * 封面图（特色图）
     */
    private String cover;

    /**
     * 媒体总数
     */
    private int total;

    /**
     * 按上传顺序排列的媒体列表
     */
    private List<MediaItem> items;

    /**
     * 单个媒体：type=image（直接展示）| video（iframe 嵌入播放）
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MediaItem implements Serializable {

        private static final long serialVersionUID = 1L;

        /**
         * image / video
         */
        private String type;

        /**
         * 图片直链或视频 embed 页地址
         */
        private String url;
    }
}
