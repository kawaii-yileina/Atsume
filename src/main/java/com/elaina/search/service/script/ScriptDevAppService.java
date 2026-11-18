package com.elaina.search.service.script;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.dto.script.ScriptDevTaskCreateRequest;
import com.elaina.search.model.vo.script.ScriptDevTaskVO;
import com.elaina.search.model.vo.script.ScriptRevisionVO;
import com.elaina.search.model.vo.script.ScriptSourceVO;

/**
 * 脚本工坊用户侧编排服务（A4.1 P4）：任务创建/查询、修订启用/申请公开/删除、可见源清单
 *
 * @author elaina
 */
public interface ScriptDevAppService {

    /**
     * 创建开发任务并异步提交执行
     */
    ScriptDevTaskVO createTask(long userId, ScriptDevTaskCreateRequest request);

    /**
     * 查询自己的任务（按任务号）
     */
    ScriptDevTaskVO getTask(long userId, String taskNo);

    /**
     * 我的任务分页
     */
    IPage<ScriptDevTaskVO> listTasks(long userId, long current, long pageSize);

    /**
     * 取消排队中/执行中的任务（仅本人）
     */
    boolean cancel(long userId, long taskId);

    /**
     * 重新开始失败/已取消的任务（仅本人）：复用原参数重新入队执行
     */
    boolean retry(long userId, long taskId);

    /**
     * 我的修订分页
     */
    IPage<ScriptRevisionVO> listRevisions(long userId, long current, long pageSize);

    /**
     * 修订详情（仅本人）
     */
    ScriptRevisionVO getRevision(long userId, long revisionId);

    /**
     * 私有源自助启用：落 script_source（PRIVATE）→ 热重载 → 立即可搜
     */
    boolean apply(long userId, long revisionId);

    /**
     * 申请公开：READY_TO_APPLY → PENDING_ADMIN（等待管理员审核）
     */
    boolean requestPublic(long userId, long revisionId);

    /**
     * 删除自己的修订（已生效不可删）
     */
    boolean deleteRevision(long userId, long revisionId);

    /**
     * 对当前用户可见的生效脚本源
     */
    List<ScriptSourceVO> listSources(Long userId);
}
