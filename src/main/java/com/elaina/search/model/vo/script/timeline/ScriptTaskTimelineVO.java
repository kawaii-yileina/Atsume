package com.elaina.search.model.vo.script.timeline;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

import lombok.Builder;
import lombok.Getter;

/**
 * 脚本工坊任务时间线（用户可见）。
 *
 * 任务级给结论和下一步，轮次级给每轮改了什么、卡在哪一步，
 * 事件级给一行现象和可展开的技术细节。
 *
 * @author elaina
 */
@Getter
@Builder
public class ScriptTaskTimelineVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long taskId;

    private String taskNo;

    private String scriptName;

    private String status;

    private String stage;

    private Integer roundNo;

    /**
     * 结论代码：RUNNING / READY / READY_WITH_WARNING / FAILED / CANCELED
     */
    private String conclusionCode;

    private String conclusionText;

    /**
     * 用户接下来能做什么；已可启用时为启用提示
     */
    private String nextAction;

    private List<ScriptTimelineRoundVO> rounds;

    private LocalDateTime updateTime;
}
