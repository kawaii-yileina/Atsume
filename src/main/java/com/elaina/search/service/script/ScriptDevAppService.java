package com.elaina.search.service.script;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.dto.script.ScriptDevTaskCreateRequest;
import com.elaina.search.model.vo.script.ScriptDevTaskVO;
import com.elaina.search.model.vo.script.ScriptRevisionVO;
import com.elaina.search.model.vo.script.ScriptSourceVO;
import com.elaina.search.model.vo.script.timeline.ScriptTaskTimelineVO;

/**
 * 脚本工坊用户侧编排服务（A4.1 P4）。
 *
 * 桌面版单用户，任务与修订按本机范围处理。
 *
 * @author elaina
 */
public interface ScriptDevAppService {

    /**
     * 创建脚本开发任务。
     */
    ScriptDevTaskVO createTask(ScriptDevTaskCreateRequest request);

    /**
     * 按任务号取任务。
     */
    ScriptDevTaskVO getTask(String taskNo);

    /**
     * 任务分页。
     */
    IPage<ScriptDevTaskVO> listTasks(long current, long pageSize);

    /**
     * 取消任务。
     */
    boolean cancel(long taskId);

    /**
     * 重试任务。
     */
    boolean retry(long taskId);

    /**
     * 修订分页。
     */
    IPage<ScriptRevisionVO> listRevisions(long current, long pageSize);

    /**
     * 单条修订详情。
     */
    ScriptRevisionVO getRevision(long revisionId);

    /**
     * 任务时间线。
     */
    ScriptTaskTimelineVO getTaskTimeline(long taskId);

    /**
     * 启用修订。
     */
    boolean apply(long revisionId);

    /**
     * 删除修订。
     */
    boolean deleteRevision(long revisionId);

    /**
     * 本机可用脚本源列表。
     */
    List<ScriptSourceVO> listSources();
}
