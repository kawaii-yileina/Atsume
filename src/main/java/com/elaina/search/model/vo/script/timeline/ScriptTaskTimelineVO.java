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
     * 失败后保留的续跑节点标识；为空表示下次重试从生成脚本开始
     */
    private String resumeNode;

    /**
     * 续跑节点的中文名，前端直接展示
     */
    private String resumeNodeText;

    /**
     * 续跑时复用的修订 id
     */
    private Long resumeRevisionId;

    /**
     * 续跑时复用修订所属的轮次
     */
    private Integer resumeRoundNo;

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
