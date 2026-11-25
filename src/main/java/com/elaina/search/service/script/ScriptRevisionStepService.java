package com.elaina.search.service.script;

import java.util.List;

import com.elaina.search.model.entity.script.ScriptRevisionStep;

/**
 * 脚本修订步骤结果服务：通用步骤结果的写入与读取。
 *
 * 工作流引擎只依赖本接口，不直接访问 Mapper，保证分层依赖方向不变。
 *
 * @author elaina
 */
public interface ScriptRevisionStepService {

    /**
     * 标记步骤开始：不存在则新建，已存在则覆盖为 RUNNING 并递增 attempt_no。
     */
    void begin(long revisionId, int roundNo, String stepId, String stepName);

    /**
     * 写入步骤终态：不存在则补建一行，已存在则更新结果。
     */
    void finish(long revisionId, int roundNo, String stepId, String stepName,
                String status, String summary, String detailJson, long durationMs);

    /**
     * 按修订读取全部步骤结果，供时间线和排查使用。
     */
    List<ScriptRevisionStep> listByRevision(long revisionId);
}
