package com.elaina.search.service.script;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.enums.ScriptSourceStatusEnum;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.model.vo.script.ScriptSourceVO;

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
 * 已存在的源沿用其原可见性，避免把公开源私有化。
     */
    ScriptSource applyRevision(ScriptRevision revision, ScriptVisibilityEnum requestedVisibility);

    boolean disable(long id);

    boolean enable(long id);

    /**
     * 由源所有者或管理员切换启用/停用状态。
     *
     * @param id     源 id
     * @param userId 当前用户
     * @param admin  是否管理员
     * @param status 目标状态
     */
    boolean updateStatus(long id, long userId, boolean admin, ScriptSourceStatusEnum status);

    /**
     * 删除脚本源，仅所有者或管理员可操作。
     *
     * @param id     源 id
     * @param userId 当前用户
     * @param admin  是否管理员
     */
    boolean delete(long id, long userId, boolean admin);

    /**
     * 更新脚本的图片代理主机声明（脚本元数据 imageProxyHosts）。
     * 仅资源所有者或管理员可修改。
     */
    boolean updateImageProxyHosts(long id, long userId, boolean admin, List<String> imageProxyHosts);

    /**
     * 脚本级图片代理开关（脚本元数据 imageProxy）：true 时代理该脚本返回的全部图片。
     * 仅资源所有者或管理员可修改。
     */
    boolean updateImageProxyFlag(long id, long userId, boolean admin, boolean imageProxy);

    /**
     * 修改脚本源可见性（PRIVATE / PUBLIC）。仅资源所有者或管理员可修改。
     */
    boolean updateVisibility(long id, long userId, boolean admin, String visibility);

    /**
     * 覆盖脚本内容：要求元数据可解析、脚本名不变，且通过静态扫描。
     * 仅资源所有者或管理员可修改。
     */
    boolean updateContent(long id, long userId, boolean admin, String content);

    /**
     * 校验并返回可编辑的脚本源：不存在抛 NOT_FOUND，非所有者且非管理员抛 NO_AUTH
     */
    ScriptSource requireEditable(long id, long userId, boolean admin);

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
