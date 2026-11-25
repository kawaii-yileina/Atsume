package com.elaina.search.model.vo.script.timeline;

import java.io.Serializable;
import java.util.List;

import lombok.Builder;
import lombok.Getter;

/**
 * 时间线中的一轮：对应一个修订版本和该轮的全部事件。
 *
 * @author elaina
 */
@Getter
@Builder
public class ScriptTimelineRoundVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Integer roundNo;

    private Long revisionId;

    private String revisionStatus;

    private String revisionStatusText;

    /**
     * 分页验收：PASS / FAIL / SKIPPED
     */
    private String paginationStatus;

    /**
     * 该轮一句话结论（用户可读）
     */
    private String conclusionText;

    private List<ScriptTimelineEventVO> events;
}
