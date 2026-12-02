package com.elaina.search.script.analyze;

import java.util.List;
import java.util.regex.Pattern;

import org.mozilla.javascript.RhinoException;

import org.apache.commons.lang3.StringUtils;

/**
 * 脚本语言边界。
 *
 * 沙箱执行引擎支持 Promise，但静态检查用的 Rhino 不支持 async/await 和 class；
 * 两套能力不一致时，生成出来的脚本会永远卡在静态检查。这里把“脚本允许的语法子集”
 * 集中成一份规则，提示词和错误说明都从这里生成，避免文档与检查器各写一套。
 *
 * @author elaina
 */
public final class ScriptLanguageGuide {

    /**
     * 一条语言限制：名称、命中模式、给模型的写法要求。
     */
    public record Rule(String name, Pattern pattern, String guidance) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule("async/await", Pattern.compile("(?i)\\b(async|await)\\b"),
                    "禁止 async/await。脚本是同步执行的，网络请求用 http.get / http.post / http.postJson"),
            new Rule("class", Pattern.compile("(?i)\\bclass\\b"),
                    "禁止 class。用 var 和 function 组织代码"),
            new Rule("import/export", Pattern.compile("(?i)^\\s*(import|export)\\b"),
                    "禁止 ES Module 语法。脚本是单文件，不写 import/export"));

    private ScriptLanguageGuide() {
    }

    /**
     * 渲染成系统提示词里的一段，供 {@code AgentScriptGenerator} 注入。
     */
    public static String promptGuidance() {
        StringBuilder text = new StringBuilder("脚本语法限制（违反会被静态检查拒绝）：");
        for (Rule rule : RULES) {
            text.append("\n- ").append(rule.name()).append("：").append(rule.guidance());
        }
        return text.toString();
    }

    /**
     * 把 Rhino 的泛化语法错误翻译成可执行的说明。
     *
     * 只在解析失败后调用，避免把字符串里的关键字误判成语法问题。
     *
     * @param error  Rhino 解析异常
     * @param source 脚本原文
     */
    public static String describe(RhinoException error, String source) {
        int lineNumber = Math.max(error.lineNumber(), 0);
        String line = lineAt(source, lineNumber);
        for (Rule rule : RULES) {
            if (rule.pattern().matcher(line).find()) {
                return "脚本语法错误（第 " + lineNumber + " 行疑似 " + rule.name() + "）："
                        + rule.guidance()
                        + "。原始错误：" + StringUtils.abbreviate(error.getMessage(), 160);
            }
        }
        return "脚本语法错误（第 " + lineNumber + " 行）：" + error.getMessage();
    }

    /**
     * 取指定行内容；行号越界时返回空串。
     */
    private static String lineAt(String source, int lineNumber) {
        if (source == null || lineNumber <= 0) {
            return "";
        }
        String[] lines = source.split("\n", -1);
        return lineNumber <= lines.length ? lines[lineNumber - 1] : "";
    }
}
