package com.elaina.search.service.script;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.vo.script.ScriptRevisionDetailVO;
import com.elaina.search.model.vo.script.ScriptRevisionVO;
import com.elaina.search.script.doctor.review.ReviewVerdict;

/**
 * 脚本工坊管理端服务（A4.1 P5）：公开申请审核、源禁用/启用、AI 预审
 * 管理员是唯一放行闸门；AI 审核仅作参考。
 *
 * @author elaina
 */
public interface ScriptAdminService {

    /**
     * 修订分页（可按状态过滤）
     */
    IPage<ScriptRevisionVO> pageRevisions(long current, long pageSize, String status);

    /**
     * 修订详情（含审计事件）
     */
    ScriptRevisionDetailVO getRevisionDetail(long revisionId);

    /**
     * 管理员触发的独立 AI 复审（辅助决策，不改变状态）
     */
    ReviewVerdict aiReview(long revisionId, long adminId);

    /**
     * 放行公开：PENDING_ADMIN → 落 PUBLIC 源 → APPLIED → 热重载
     */
    boolean approve(long revisionId, long adminId);

    /**
     * 驳回公开申请：PENDING_ADMIN → REJECTED
     */
    boolean reject(long revisionId, long adminId, String reason);

    /**
     * 生效源分页
     */
    IPage<ScriptSource> pageSources(long current, long pageSize, String visibility, String status);

    /**
     * 禁用生效源（含内置），立即从注册表剔除
     */
    boolean disableSource(long sourceId, long adminId);

    /**
     * 启用生效源
     */
    boolean enableSource(long sourceId, long adminId);
}
