package com.elaina.search.model;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 连续内容发布单元：章节、卷、话、季或集。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkUnit implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * CHAPTER / VOLUME / EPISODE / SEASON
     */
    private String type;

    private Integer index;

    private String title;

    private String url;

    private String publishedAt;

    private Integer parentIndex;
}
