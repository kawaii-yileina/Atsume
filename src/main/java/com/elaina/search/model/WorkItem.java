package com.elaina.search.model;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 连续内容作品摘要，供小说、漫画、番剧、连续剧搜索结果使用。
 *
 * 与 GalleryItem 分离，避免把章节、集数、连载状态等字段塞进图片模型。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkItem implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * novel / comic / anime / drama
     */
    private String contentType;

    private String title;

    private String originalTitle;

    private String coverUrl;

    private String description;

    private String author;

    private String artist;

    private List<String> tags;

    /**
     * ONGOING / COMPLETED / UNKNOWN
     */
    private String status;

    private Integer year;

    private String region;

    private String language;

    private Long totalUnits;

    private String latestUnit;

    private String updatedAt;

    private String sourceName;

    private String sourceUrl;

    /**
     * 作品详情入口，用于打开作品页或外链源站。
     */
    private String detailUrl;

    /**
     * 同一作品聚合后的多个来源；单来源作品也可包含一项。
     */
    private List<WorkSource> sources;

    /**
     * 类型特有字段，例如 wordCount、chapterCount、episodeCount、season、rating。
     */
    private Map<String, Object> attributes;
}
