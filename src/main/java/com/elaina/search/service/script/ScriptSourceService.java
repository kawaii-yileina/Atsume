package com.elaina.search.service.script;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.enums.ScriptSourceStatusEnum;
import com.elaina.search.model.vo.script.ScriptSourceHistoryVO;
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
     * 管理端分页
     */
    IPage<ScriptSource> page(long current, long pageSize, String status);

    /**
     * 将某个修订版本落为生效源（owner 自助启用=PRIVATE；管理员放行=PUBLIC）
 * 已存在的源沿用其原可见性，避免把公开源私有化。
     */
    ScriptSource applyRevision(ScriptRevision revision);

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
    boolean updateStatus(long id, ScriptSourceStatusEnum status);

    /**
     * 删除脚本源，仅所有者或管理员可操作。
     *
     * @param id     源 id
     * @param userId 当前用户
     * @param admin  是否管理员
     */
    boolean delete(long id);

    /**
     * 更新脚本的图片代理主机声明（脚本元数据 imageProxyHosts）。
     * 仅资源所有者或管理员可修改。
     */
    boolean updateImageProxyHosts(long id, List<String> imageProxyHosts);

    /**
     * 脚本级图片代理开关（脚本元数据 imageProxy）：true 时代理该脚本返回的全部图片。
     * 仅资源所有者或管理员可修改。
     */
    boolean updateImageProxyFlag(long id, boolean imageProxy);

    /**
     * 覆盖脚本内容：要求元数据可解析、脚本名不变，且通过静态扫描。
     * 仅资源所有者或管理员可修改。保存前会自动留一份旧内容快照。
     */
    boolean updateContent(long id, String content);

    /**
     * 源码历史（新的在前，不含全文）；仅资源所有者或管理员可查看。
     */
    List<ScriptSourceHistoryVO> listHistory(long id, int limit);

    /**
     * 单份历史详情（含全文）；仅资源所有者或管理员可查看。
     */
    ScriptSourceHistoryVO getHistory(long id, long historyId);

    /**
     * 回退到指定历史版本：先为当前内容留快照，再按校验规则写回。
     * 校验不通过时拒绝回退，不会把坏脚本写进注册表。
     */
    boolean rollback(long id, long historyId);

    /**
     * 校验并返回可编辑的脚本源：不存在抛 NOT_FOUND，非所有者且非管理员抛 NO_AUTH
     */
    ScriptSource requireEditable(long id);

    /**
     * 标记脚本重载成功：清零失败计数、刷新重载时间并重置健康记录
     */
    void markReloaded(String scriptName);

    ScriptSourceVO toVo(ScriptSource source);

    List<ScriptSourceVO> toVoList(List<ScriptSource> sources);
}
