package com.elaina.search.script.doctor.generate;

import java.util.List;

import com.elaina.search.model.enums.ScriptDevKindEnum;

/**
 * 脚本生成请求（A4.1 §9.6）
 *
 * @param scriptName      目标脚本名
 * @param kind            NEW（新建）/ FIX（修复）
 * @param targetUrl       目标站点地址
 * @param requirement     用户需求描述
 * @param previousContent 上一轮脚本（首轮为 null；修订时用于对照）
 * @param feedback        上一轮失败反馈（静态/审核/测试/质量问题）
 * @author elaina
 */
public record ScriptGenerationRequest(String scriptName, ScriptDevKindEnum kind, String targetUrl,
                                      String requirement, String previousContent, List<String> feedback) {
}
