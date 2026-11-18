package com.elaina.search.model.vo.work;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/**
 * 观看进度视图：用于详情页续播与"继续观看"列表
 *
 * @author elaina
 */
@Getter
@Builder
public class WatchProgressVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String contentType;

    private String contentKey;

    private String title;

    private String coverUrl;

    private String detailUrl;

    private String sourceName;

    private Integer unitIndex;

    private String unitTitle;

    private String unitUrl;

    private Integer positionSeconds;

    private Integer durationSeconds;

    private LocalDateTime updateTime;
}
