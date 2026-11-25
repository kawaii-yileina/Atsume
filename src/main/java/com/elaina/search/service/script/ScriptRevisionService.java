package com.elaina.search.service.script;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptRevisionEvent;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.model.vo.script.ScriptRevisionVO;

/**
 * 脚本修订版本服务（A4.1）：append-only 的每轮尝试与全链路审计
 *
 * @author elaina
 */
public interface ScriptRevisionService {

    /**
     * 落库一轮修订（append-only）
     */
    ScriptRevision create(ScriptRevision revision);

    ScriptRevision getById(long id);

    List<ScriptRevision> listByTask(long taskId);

    /**
     * 任务的最新一轮修订（不存在返回 null）
     */
    ScriptRevision getLatestByTask(long taskId);

    IPage<ScriptRevision> page(long current, long pageSize);

    IPage<ScriptRevision> adminPage(long current, long pageSize, String status);

    /**
     * 更新修订状态
     */
    void updateStatus(long id, ScriptRevisionStatusEnum status);

    /**
     * 更新修订（阶段报告等字段；仅非空字段生效）
     */
    void update(ScriptRevision revision);

    /**
     * 删除修订（owner 自助；已生效的不可删）
     */
    boolean delete(long id);

    /**
     * 任务进入新一轮时，把此前非终态的修订标记为 SUPERSEDED
     */
    void supersedePrevious(long taskId, long exceptRevisionId);

    /**
     * 追加审计事件（每步一行）
     */
    void appendEvent(ScriptRevisionEvent event);

    /**
     * 更新一条已存在的审计事件（用于把 RUNNING 推进到终态，保持同一行，便于时间线原地刷新）
     */
    void updateEvent(ScriptRevisionEvent event);

    List<ScriptRevisionEvent> listEvents(long revisionId);

    ScriptRevisionVO toVo(ScriptRevision revision);

    List<ScriptRevisionVO> toVoList(List<ScriptRevision> revisions);

    /**
     * 补齐修订 VO 的任务上下文（任务号、目标站点）与展示名，供列表/详情展示
     */
    ScriptRevisionVO enrich(ScriptRevisionVO vo);

    /**
     * 批量补齐修订 VO 的任务上下文与展示名（列表页一次查询，避免 N+1）
     */
    List<ScriptRevisionVO> enrich(List<ScriptRevisionVO> vos);
}
