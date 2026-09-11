package com.elaina.search.script.skill;

import java.util.List;
import java.util.Optional;

/**
 * 技能知识库 SPI（A4.1 §9.1）：为生成 Agent 提供分级上下文（协议/最佳实践/本站范式）
 * <p>内置 classpath 实现；可扩展远程技能仓库。</p>
 *
 * @author elaina
 */
public interface SkillProvider {

    /**
     * 全部技能（按名称排序）
     */
    List<Skill> list();

    /**
     * 按名称读取技能
     */
    Optional<Skill> get(String name);
}
