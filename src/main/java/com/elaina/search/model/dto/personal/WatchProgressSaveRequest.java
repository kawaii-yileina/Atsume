package com.elaina.search.model.dto.personal;

import lombok.Data;

/**
 * 观看进度上报：单元与播放位置都可缺省（章节类只报单元）
 *
 * @author elaina
 */
@Data
public class WatchProgressSaveRequest {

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
}
