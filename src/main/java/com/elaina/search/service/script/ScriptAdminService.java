package com.elaina.search.service.script;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.vo.script.ScriptRevisionDetailVO;
import com.elaina.search.model.vo.script.ScriptRevisionVO;
import com.elaina.search.script.doctor.review.ReviewVerdict;

/**
 * 脚本工坊维护服务（A4.1 P5）：修订分页、详情、AI 预审、源禁用/启用。
 *
 * 桌面版没有管理员角色，这些操作直接由本机使用者触发；AI 审核仅作参考。
 * 注意：这批接口目前没有客户端入口，后续僵尸接口清理时整体删除。
 *
 * @author elaina
 */
public interface ScriptAdminService {

    /**
     * 修订分页（可按状态过滤）。
     */
    IPage<ScriptRevisionVO> pageRevisions(long current, long pageSize, String status);

    /**
     * 修订详情（含审计事件）。
     */
    ScriptRevisionDetailVO getRevisionDetail(long revisionId);

    /**
     * 独立 AI 复审（辅助决策，不改变状态）。
     */
    ReviewVerdict aiReview(long revisionId);

    /**
     * 生效源分页。
     */
    IPage<ScriptSource> pageSources(long current, long pageSize, String status);

    /**
     * 禁用生效源（含内置），立即从注册表剔除。
     */
    boolean disableSource(long sourceId);

    /**
     * 启用生效源。
     */
    boolean enableSource(long sourceId);
}
