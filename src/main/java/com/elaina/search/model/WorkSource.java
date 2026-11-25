package com.elaina.search.model;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 同一作品的一个播放/阅读来源。
 *
 * 番剧聚合时先按作品归并，再让用户选择具体播放源。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkSource implements Serializable {

    private static final long serialVersionUID = 1L;

    private String sourceName;

    private String scriptName;

    private String sourceUrl;

    private String detailUrl;

    /**
     * 该来源搜索到的作品名。
     *
     * 不同站点的译名可能和 Bangumi 不一致，选源时展示它让用户做二次确认。
     */
    private String title;

    private String latestUnit;

    private Long totalUnits;

    private String updatedAt;
}
