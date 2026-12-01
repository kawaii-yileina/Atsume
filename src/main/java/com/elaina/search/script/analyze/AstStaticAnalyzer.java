package com.elaina.search.script.analyze;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptMetaParseResult;
import com.elaina.search.script.model.ScriptMetaParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.enums.SearchTypeEnum;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.mozilla.javascript.CompilerEnvirons;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.Parser;
import org.mozilla.javascript.RhinoException;
import org.mozilla.javascript.ast.AstNode;
import org.mozilla.javascript.ast.AstRoot;
import org.mozilla.javascript.ast.FunctionCall;
import org.mozilla.javascript.ast.FunctionNode;
import org.mozilla.javascript.ast.Name;
import org.mozilla.javascript.ast.PropertyGet;
import org.mozilla.javascript.ast.StringLiteral;
import org.springframework.stereotype.Component;

/**
 * AST 静态分析器（A4.1 §9.3 L1）：用 Rhino 解析器构建 AST 后遍历（**非正则**）
 * 拦截：Java 互操作逃逸口、危险点号调用链、硬编码凭据；强制：元数据完整 + allowedHosts 声明 +
 * search 函数存在 + 长度上限。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class AstStaticAnalyzer implements ScriptStaticAnalyzer {

    /**
     * 禁止出现的标识符（GraalJS/宿主逃逸口）
     */
    private static final Set<String> FORBIDDEN_IDENTIFIERS = Set.of(
            "java", "javax", "Java", "Packages", "Polyglot", "load", "loadWithNewGlobal",
            "exit", "quit", "importClass", "importPackage", "getClass", "require");

    /**
     * 禁止的点号调用链前缀
     */
    private static final Set<String> FORBIDDEN_PREFIXES = Set.of(
            "java.", "javax.", "Java.", "Packages.", "Polyglot.",
            "System.", "Runtime.", "ProcessBuilder", "Files.", "Paths.",
            "Class.", "Thread.", "Reflect.", "Unsafe.");

    /**
     * Agent 的侦查工具名。脚本沙箱里没有这些函数，出现即说明模型把工具名当成了脚本 API。
     */
    private static final Set<String> AGENT_TOOL_NAMES = Set.of(
            "fetchPage", "fetchJson", "postJson");

    /**
     * 疑似硬编码凭据：字面量含凭据关键词 + 分隔符 + 足够长度
     */
    private static final Pattern CREDENTIAL_LITERAL = Pattern.compile(
            "(?i)(cookie|authorization|bearer|sessionid|phpsessid|api[_-]?key|access[_-]?token|secret)");

    private final ScriptProperties properties;

    @Override
    public StaticAnalysisResult analyze(String content) {
        List<String> violations = new ArrayList<>();
        if (content == null || content.isBlank()) {
            return StaticAnalysisResult.fail(List.of("脚本内容为空"));
        }
        if (content.length() > properties.getDevMaxScriptLength()) {
            return StaticAnalysisResult.fail(List.of("脚本长度超过上限 " + properties.getDevMaxScriptLength()));
        }

        // 1. 元数据完整性（meta + searchType + allowedHosts）
        ScriptMetaParseResult metaResult = ScriptMetaParser.parseDetailed(content);
        if (!metaResult.valid()) {
            violations.addAll(metaResult.errors());
        }
        ScriptMeta meta = metaResult.meta();
        if (meta != null && SearchTypeEnum.getEnumByValue(meta.getSearchType()) == null) {
            violations.add("searchType 非法或缺失: " + meta.getSearchType());
        }
        if (meta != null && (meta.getAllowedHosts() == null || meta.getAllowedHosts().isEmpty())) {
            violations.add("必须在元数据中声明 allowedHosts（出网域名白名单）");
        }

        // 2. AST 遍历：标识符 / 点号调用链 / 硬编码凭据 / search 函数
        // 语言级别必须显式设成 ES6，否则 const/let、展开、可选链这些常规写法会被当成语法错误
        AstRoot root;
        CompilerEnvirons environs = new CompilerEnvirons();
        environs.setLanguageVersion(Context.VERSION_ES6);
        try {
            root = new Parser(environs).parse(content, "atsume-script", 1);
        } catch (RhinoException e) {
            violations.add(ScriptLanguageGuide.describe(e, content));
            return StaticAnalysisResult.fail(violations);
        }
        boolean[] hasSearch = {false};
        boolean[] hasDetail = {false};
        root.visit(node -> {
            if (node instanceof Name name) {
                String id = name.getIdentifier();
                if (FORBIDDEN_IDENTIFIERS.contains(id)) {
                    violations.add("禁止使用标识符: " + id);
                }
            } else if (node instanceof PropertyGet propertyGet) {
                String dotted = dottedPath(propertyGet);
                if (dotted != null) {
                    for (String prefix : FORBIDDEN_PREFIXES) {
                        if (dotted.startsWith(prefix)) {
                            violations.add("禁止的调用链: " + dotted);
                            break;
                        }
                    }
                }
            } else if (node instanceof StringLiteral literal) {
                String value = literal.getValue();
                if (value != null && value.length() >= 16
                        && CREDENTIAL_LITERAL.matcher(value).find()
                        && (value.contains("=") || value.contains(":"))) {
                    violations.add("疑似硬编码凭据（请改用用户凭据机制，勿写入脚本）");
                }
            } else if (node instanceof FunctionCall call
                    && call.getTarget() instanceof Name name
                    && AGENT_TOOL_NAMES.contains(name.getIdentifier())) {
                violations.add("脚本里没有 " + name.getIdentifier()
                        + "，请用 http.get / http.post / http.postJson");
            } else if (node instanceof FunctionNode function
                    && "search".equals(function.getName())) {
                hasSearch[0] = true;
            } else if (node instanceof FunctionNode function
                    && "detail".equals(function.getName())) {
                hasDetail[0] = true;
            }
            return true;
        });
        if (!hasSearch[0]) {
            violations.add("缺少 search(keyword, page, opts) 函数");
        }
        if (meta != null && SearchTypeEnum.ANIME.getValue().equals(meta.getSearchType())
                && !hasDetail[0]) {
            violations.add("脚本必须实现 detail(url) 才能解析视频直链");
        }

        if (violations.isEmpty()) {
            return StaticAnalysisResult.pass();
        }
        // 去重（同一违规可能多次出现）
        List<String> distinct = violations.stream().distinct().toList();
        log.debug("static analysis failed, violations={}", distinct);
        return StaticAnalysisResult.fail(distinct);
    }

    /**
     * 把 PropertyGet 链还原为点号路径（如 System.exit / Java.type）
     */
    private String dottedPath(AstNode node) {
        if (node instanceof Name name) {
            return name.getIdentifier();
        }
        if (node instanceof PropertyGet propertyGet) {
            String left = dottedPath(propertyGet.getLeft());
            String right = propertyGet.getRight() instanceof Name name
                    ? name.getIdentifier() : null;
            if (left == null || right == null) {
                return null;
            }
            return left + "." + right;
        }
        return null;
    }
}
