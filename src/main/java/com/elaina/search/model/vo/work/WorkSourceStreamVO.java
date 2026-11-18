package com.elaina.search.model.vo.work;

import java.io.Serializable;
import java.util.List;

import com.elaina.search.model.WorkResource;
import com.elaina.search.model.WorkUnit;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 详情页播放源流式探测事件。
 *
 * DISCOVERED 只带来源信息，READY/FAILED 表示该来源已完成解析与可用性探测。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkSourceStreamVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String stage;

    private String sourceName;

    private String scriptName;

    private String sourceUrl;

    private String detailUrl;

    private Boolean available;

    private long latencyMs;

    private String message;

    private List<WorkUnit> units;

    private List<WorkResource> resources;
}
