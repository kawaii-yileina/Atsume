package com.elaina.search.script.doctor.generate;

/**
 * 脚本生成器 SPI（A4.1 §9.1 / §9.6）：屏蔽"用哪个模型/怎么生成"
 * 编排器只依赖本接口，便于单测 mock 与替换实现。
 *
 * @author elaina
 */
public interface ScriptGenerator {

    /**
     * 生成模型是否可用（未配置时编排器应快速失败）
     */
    boolean available();

    /**
     * 生成/修订脚本
     */
    GeneratedScript generate(ScriptGenerationRequest request);
}
