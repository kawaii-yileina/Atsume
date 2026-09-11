package com.elaina.search.service;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.entity.ScriptRevision;
import com.elaina.search.model.entity.ScriptSource;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.model.vo.ScriptSourceVO;

/**
 * 生效脚本源服务（A4.1）：注册表事实源的读写与可见性管理
 *
 * @author elaina
 */
public interface ScriptSourceService {

    /**
     * 全部启用中的脚本源（注册表装载用；含内置 AI 源）
     */
    List<ScriptSource> listActive();

    /**
     * 按脚本名查询（不存在返回 null）
     */
    ScriptSource getByName(String scriptName);

    /**
     * 按主键查询（不存在返回 null）
     */
    ScriptSource getById(long id);

    /**
     * 对指定用户可见的启用源：公开源 + 其本人私有源；userId 为 null（匿名）时仅公开源
     */
    List<ScriptSource> listVisibleTo(Long userId);

    /**
     * 管理端分页
     */
    IPage<ScriptSource> adminPage(long current, long pageSize, String visibility, String status);

    /**
     * 将某个修订版本落为生效源（owner 自助启用=PRIVATE；管理员放行=PUBLIC）
     * <p>已存在的源沿用其原可见性，避免把公开源私有化。</p>
     */
    ScriptSource applyRevision(ScriptRevision revision, ScriptVisibilityEnum requestedVisibility);

    boolean disable(long id);

    boolean enable(long id);

    /**
     * 标记脚本重载成功：清零失败计数并刷新重载时间
     */
    void markReloaded(String scriptName);

    /**
     * 记录连续失败计数（供健康展示与 AI 诊断）
     */
    void recordFailure(String scriptName, int failureCount);

    ScriptSourceVO toVo(ScriptSource source);

    List<ScriptSourceVO> toVoList(List<ScriptSource> sources);
}
