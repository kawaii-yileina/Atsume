package com.elaina.search.model.vo.personal;

import java.io.Serializable;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 口味画像视图（个人中心"我的画像"展示；发掘排序的数据出口）
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TasteProfileVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 偏好标签（按权重降序）
     */
    private List<TagWeight> tags;

    /**
     * 偏好关键词（按权重降序）
     */
    private List<KeywordWeight> keywords;

    /**
     * 标签 + 权重
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TagWeight implements Serializable {

        private static final long serialVersionUID = 1L;

        private String tag;

        private int weight;
    }

    /**
     * 关键词 + 权重
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class KeywordWeight implements Serializable {

        private static final long serialVersionUID = 1L;

        private String keyword;

        private int weight;
    }
}
