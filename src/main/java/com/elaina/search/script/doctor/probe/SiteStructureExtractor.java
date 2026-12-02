package com.elaina.search.script.doctor.probe;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

/**
 * 从页面 HTML 中提取可用于确认真实入口的结构事实：表单 action、输入参数名，
 * 以及搜索、筛选、分类、分页相关链接。
 *
 * 只输出页面上真实存在的内容，不做框架惯例推断；模型据此构造搜索地址后仍须实际请求验证。
 *
 * @author elaina
 */
public final class SiteStructureExtractor {

    /**
     * 与搜索、筛选、分页相关的链接特征。
     */
    private static final Pattern RELEVANT_LINK = Pattern.compile(
            "(search|tag|category|filter|sort|page|keyword|q=)", Pattern.CASE_INSENSITIVE);

    private static final Pattern RELEVANT_TEXT = Pattern.compile(
            "(搜索|搜|筛选|分类|标签|分页|下一页|上一页|全部|最新)", Pattern.CASE_INSENSITIVE);

    /**
     * 栏目、分页、登录这类非详情路径，不作为详情页候选
     */
    private static final Pattern JUNK_PATH = Pattern.compile(
            "/(tag|tags|category|categories|author|search|page|feed|rss|login|register|wp-|"
                    + "comment|about|contact)(/|$|\\.)");

    private static final int MAX_FORMS = 10;

    private static final int MAX_INPUTS_PER_FORM = 15;

    private static final int MAX_LINKS = 30;

    private static final int MAX_URL_CHARS = 300;

    private SiteStructureExtractor() {
    }

    /**
     * 生成页面结构摘要。
     *
     * @param html    页面 HTML
     * @param baseUrl 当前页面地址，用于解析相对链接
     * @param maxChars 输出字符上限
     * @return 可直接交给探查模型的结构事实
     */
    public static String describe(String html, String baseUrl, int maxChars) {
        if (StringUtils.isBlank(html)) {
            return "页面结构：没有可解析的 HTML 内容";
        }
        Document document = Jsoup.parse(html, StringUtils.defaultString(baseUrl));
        StringBuilder text = new StringBuilder();
        text.append("页面结构（只包含页面里真实存在的表单和链接）：\n");
        text.append("标题：").append(StringUtils.defaultIfBlank(document.title(), "未确认")).append('\n');

        appendForms(document, text);
        appendLinks(document, text);

        if (text.indexOf("表单：") < 0 && text.indexOf("相关链接：") < 0) {
            text.append("未发现表单、搜索参数或搜索/筛选/分页链接\n");
        }
        text.append('\n').append(ImageSourceAnalyzer.analyze(document, baseUrl)
                .describe(Math.max(maxChars / 2, 800)));
        return StringUtils.abbreviate(text.toString(), Math.max(maxChars, 500));
    }

    private static void appendForms(Document document, StringBuilder text) {
        Elements forms = document.select("form");
        if (forms.isEmpty()) {
            return;
        }
        text.append("表单：\n");
        int count = 0;
        for (Element form : forms) {
            if (count++ >= MAX_FORMS) {
                break;
            }
            String action = StringUtils.defaultIfBlank(form.absUrl("action"), form.attr("action"));
            String method = StringUtils.defaultIfBlank(form.attr("method"), "GET").toUpperCase(Locale.ROOT);
            text.append("- ").append(method).append(' ')
                    .append(StringUtils.defaultIfBlank(action, "未确认")).append(" 输入: ");
            Elements inputs = form.select("input[name], select[name], textarea[name]");
            int inputCount = 0;
            for (Element input : inputs) {
                if (inputCount++ >= MAX_INPUTS_PER_FORM) {
                    break;
                }
                if (inputCount > 1) {
                    text.append(", ");
                }
                text.append(input.attr("name"));
                String type = input.attr("type");
                if (StringUtils.isNotBlank(type)) {
                    text.append('(').append(type).append(')');
                }
                String placeholder = input.attr("placeholder");
                if (StringUtils.isNotBlank(placeholder)) {
                    text.append('[').append(placeholder).append(']');
                }
            }
            text.append('\n');
        }
    }

    private static void appendLinks(Document document, StringBuilder text) {
        Map<String, String> links = new LinkedHashMap<>();
        String baseHost = hostOf(document.baseUri());
        for (Element link : document.select("a[href]")) {
            String url = link.absUrl("href");
            String label = StringUtils.trim(link.text());
            if (StringUtils.isBlank(url) || !isRelevant(link, url, label, baseHost)) {
                continue;
            }
            links.putIfAbsent(StringUtils.abbreviate(url, MAX_URL_CHARS),
                    StringUtils.abbreviate(label, 60));
            if (links.size() >= MAX_LINKS) {
                break;
            }
        }
        if (links.isEmpty()) {
            return;
        }
        text.append("相关链接：\n");
        links.forEach((url, label) -> text.append("- ").append(url)
                .append(StringUtils.isBlank(label) ? "" : " （" + label + "）")
                .append('\n'));
    }

    private static boolean isRelevant(Element link, String url, String label, String baseHost) {
        if (RELEVANT_LINK.matcher(url).find() || RELEVANT_TEXT.matcher(label).find()) {
            return true;
        }
        // 列表卡片链接：带缩略图、同站、不是栏目/分页。模型需要它才能找到真实详情页。
        if (link.selectFirst("img") == null) {
            return false;
        }
        String host = hostOf(url);
        if (host == null || baseHost == null || !host.equalsIgnoreCase(baseHost)) {
            return false;
        }
        String path;
        try {
            path = StringUtils.defaultIfBlank(URI.create(url).getPath(), "/");
        } catch (RuntimeException e) {
            return false;
        }
        return !JUNK_PATH.matcher(path.toLowerCase(Locale.ROOT)).find();
    }

    private static String hostOf(String url) {
        try {
            return StringUtils.lowerCase(URI.create(StringUtils.defaultString(url)).getHost());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
