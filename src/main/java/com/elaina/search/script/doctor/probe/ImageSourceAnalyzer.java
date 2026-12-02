package com.elaina.search.script.doctor.probe;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * 从详情页 HTML 中发现真实图片集合所在的位置。
 *
 * 只报告页面里真实存在的候选，不假设某个主题或插件：内嵌 JSON、JSON-LD、
 * 脚本里的图片数组、懒加载属性、正文容器里的 img、整页 img 都会分别列出，
 * 并带上数量、域名和示例。探查模型据实写入画像，生成阶段按优先级取图。
 *
 * 图片可能来自脚本里的阅读器（数据在 JSON 里，img 标签是空的），也可能直接是
 * 正文里的 img。两类都要覆盖，不能用一套固定选择器代替。
 *
 * @author elaina
 */
public final class ImageSourceAnalyzer {

    /**
     * 图片扩展名，允许带查询串或片段
     */
    private static final Pattern IMAGE_URL = Pattern.compile(
            "https?://[^\\s\"'<>()\\\\]+?\\.(?:jpe?g|png|webp|gif|avif|bmp)(?:[?#][^\\s\"'<>()\\\\]*)?");

    /**
     * 不属于图集的图片标记：站点 logo、图标、头像、占位图、广告位
     */
    private static final Pattern JUNK_MARK = Pattern.compile(
            "(^|[^a-z0-9])(logo|icon|avatar|emoji|smiley|emoticon|qrcode|qr-code|spacer|"
                    + "placeholder|loading|advert|ads?|banner|promo|sponsor)([^a-z0-9]|$)",
            Pattern.CASE_INSENSITIVE);

    /**
     * 脚本里以站点相对路径出现的图片，例如 "/uploads/2026/03/a.jpg"
     */
    private static final Pattern RELATIVE_IMAGE = Pattern.compile(
            "[\"']((?:\\.{0,2}/)[^\"'<>\\s]+?\\.(?:jpe?g|png|webp|gif|avif|bmp)"
                    + "(?:[?#][^\"'<>\\s]*)?)[\"']",
            Pattern.CASE_INSENSITIVE);

    /**
     * 装饰图片的文件名特征；内嵌 JSON 里也会混进站点图标，必须在统计前排除
     */
    private static final Pattern JUNK_URL = Pattern.compile(
            "(^|/)(favicon|logo|icon|avatar|emoji|qrcode|spacer|placeholder|blank|pixel|1x1|loading)"
                    + "[^/]*\\.(?:jpe?g|png|webp|gif|avif|bmp)$",
            Pattern.CASE_INSENSITIVE);

    /**
     * 非正文容器：这里的图片是导航、侧栏、推荐或广告
     */
    private static final String NON_CONTENT_SELECTOR =
            "aside, footer, header, nav, [class*=sidebar], [class*=widget], [class*=related], "
                    + "[class*=recommend], [class*=footer], [class*=breadcrumb], "
                    + "[class*=ad-], [class*=ads], [class*=banner], [class*=promo], [class*=sponsor]";

    /**
     * 广告、公告、弹窗类脚本里也会放图片数组，不能当图集
     */
    private static final Pattern JUNK_CONTAINER = Pattern.compile(
            "(^|[^a-z0-9])(ads?|advert\\w*|banner|promo|sponsor|announce\\w*|notice|popup|modal)"
                    + "([^a-z0-9]|$)",
            Pattern.CASE_INSENSITIVE);

    /**
     * 正文容器候选
     */
    private static final String CONTENT_SELECTOR =
            "article, main, [class*=entry-content], [class*=post-content], [class*=article-content], "
                    + "[class*=gallery], [class*=photos], [id*=gallery], [class*=reader], .content";

    private static final String[] LAZY_ATTRIBUTES = {
            "data-src", "data-original", "data-lazy", "data-image", "data-images", "data-list",
            "data-files", "data-url"
    };

    private static final int MAX_GROUPS = 8;

    private static final int MAX_SAMPLES = 3;

    private static final int MAX_SAMPLE_CHARS = 140;

    private static final int MAX_HOSTS_PER_GROUP = 4;

    private ImageSourceAnalyzer() {
    }

    /**
     * 图片来源发现结果。
     *
     * @param groups 按可用性排序的候选来源
     * @param totalImages 页面里全部去重后的图片地址数量
     * @param hosts 全部图片域名及出现次数
     * @param nonContentImages 导航、侧栏、推荐和广告容器里的图片数量
     */
    public record Result(List<SourceGroup> groups, int totalImages, Map<String, Integer> hosts,
                         int nonContentImages) {

        public String describe(int maxChars) {
            StringBuilder text = new StringBuilder();
            text.append("图片来源发现（页面里真实存在，按优先级排序）：\n");
            if (groups.isEmpty()) {
                text.append("未找到成组的图片地址；页面可能由脚本加载图片，需要渲染后再看。\n");
            }
            int rank = 1;
            for (SourceGroup group : groups) {
                text.append(rank++).append(") ").append(group.kind()).append(' ')
                        .append(group.where()).append("：").append(group.imageCount())
                        .append(" 张");
                if (!group.hosts().isEmpty()) {
                    text.append("，域名 ").append(String.join(",", group.hosts()));
                }
                text.append('\n');
                if (!group.samples().isEmpty()) {
                    text.append("   示例：").append(String.join(" | ", group.samples())).append('\n');
                }
            }
            text.append("全页去重后图片 ").append(totalImages).append(" 张");
            if (nonContentImages > 0) {
                text.append("；导航/侧栏/推荐/广告容器 ").append(nonContentImages)
                        .append(" 张，不能当作图集");
            }
            text.append('\n');
            if (!hosts.isEmpty()) {
                text.append("图片域名统计：").append(hosts.entrySet().stream()
                                .map(entry -> entry.getKey() + "(" + entry.getValue() + ")")
                                .reduce((left, right) -> left + "，" + right)
                                .orElse(""))
                        .append('\n');
            }
            return StringUtils.abbreviate(text.toString(), Math.max(maxChars, 600));
        }

        /**
         * 页面里最大的单个来源有多少张图；用来判断静态 HTML 是否已经够用。
         */
        public int largestGroupCount() {
            return groups.stream().mapToInt(SourceGroup::imageCount).max().orElse(0);
        }
    }

    /**
     * 单个图片来源。
     *
     * @param kind 来源类型
     * @param where 页面里的位置标识
     * @param imageCount 去重后的图片数量
     * @param hosts 图片域名
     * @param samples 示例地址
     */
    public record SourceGroup(String kind, String where, int imageCount, List<String> hosts,
                              List<String> samples) {
    }

    /**
     * 分析页面里的图片来源。
     *
     * @param html 页面 HTML
     * @param baseUrl 页面地址，用于解析相对地址
     */
    public static Result analyze(String html, String baseUrl) {
        if (StringUtils.isBlank(html)) {
            return new Result(List.of(), 0, Map.of(), 0);
        }
        return analyze(Jsoup.parse(html, StringUtils.defaultString(baseUrl)), baseUrl);
    }

    /**
     * 分析已解析文档里的图片来源。
     *
     * 调用方已经为表单/链接解析过一次文档时直接复用，避免同一页面重复解析。
     *
     * @param document 已解析页面
     * @param baseUrl 页面地址，用于解析相对地址
     */
    public static Result analyze(Document document, String baseUrl) {
        if (document == null) {
            return new Result(List.of(), 0, Map.of(), 0);
        }
        List<SourceGroup> groups = new ArrayList<>();
        Set<String> allUrls = new LinkedHashSet<>();
        int[] nonContentImages = {0};

        collectScriptGroups(document, groups, allUrls, baseUrl);
        collectDataAttributeGroup(document, groups, allUrls, baseUrl);
        collectImageGroups(document, groups, allUrls, nonContentImages, baseUrl);

        groups.sort(Comparator
                .comparingInt((SourceGroup group) -> priority(group.kind()))
                .thenComparing(Comparator.comparingInt(SourceGroup::imageCount).reversed()));
        List<SourceGroup> limited = groups.size() > MAX_GROUPS
                ? List.copyOf(groups.subList(0, MAX_GROUPS)) : List.copyOf(groups);

        Map<String, Integer> hostCounts = new LinkedHashMap<>();
        for (String url : allUrls) {
            String host = hostOf(url);
            if (host != null) {
                hostCounts.merge(host, 1, Integer::sum);
            }
        }
        return new Result(limited, allUrls.size(), Map.copyOf(hostCounts), nonContentImages[0]);
    }

    /**
     * 脚本块：内嵌 JSON、JSON-LD、以及写在 JS 里的图片数组。
     */
    private static void collectScriptGroups(Document document, List<SourceGroup> groups,
                                            Set<String> allUrls, String baseUrl) {
        for (Element script : document.select("script")) {
            if (JUNK_CONTAINER.matcher(script.className() + " " + script.id()).find()) {
                continue;
            }
            String type = StringUtils.lowerCase(StringUtils.trim(script.attr("type")));
            String data = StringUtils.defaultString(script.data()).replace("\\/", "/");
            if (StringUtils.isBlank(data)) {
                continue;
            }
            List<String> urls = distinct(collectImageUrls(data, baseUrl));
            if (urls.size() < 2) {
                continue;
            }
            String kind = type.contains("json") ? "内嵌 JSON" : "脚本图片数组";
            groups.add(new SourceGroup(kind, signature(script), urls.size(),
                    hostsOf(urls), samplesOf(urls)));
            allUrls.addAll(urls);
        }
    }

    /**
     * 懒加载属性：img 或容器上直接挂着图片地址。
     */
    private static void collectDataAttributeGroup(Document document, List<SourceGroup> groups,
                                                  Set<String> allUrls, String baseUrl) {
        List<String> urls = new ArrayList<>();
        for (String attribute : LAZY_ATTRIBUTES) {
            for (Element element : document.select("[" + attribute + "]")) {
                if (isJunk(element) || inNonContent(element)) {
                    continue;
                }
                urls.addAll(collectImageUrls(
                        StringUtils.replace(element.attr(attribute), "\\/", "/"), baseUrl));
            }
        }
        List<String> distinct = distinct(urls);
        if (distinct.size() < 2) {
            return;
        }
        groups.add(new SourceGroup("懒加载属性", "img[data-src] 等属性", distinct.size(),
                hostsOf(distinct), samplesOf(distinct)));
        allUrls.addAll(distinct);
    }

    /**
     * img 标签：按正文容器分组，同时记录非正文与整页数量。
     */
    private static void collectImageGroups(Document document, List<SourceGroup> groups,
                                           Set<String> allUrls, int[] nonContentImages,
                                           String baseUrl) {
        Map<String, List<String>> byContainer = new LinkedHashMap<>();
        for (Element img : document.select("img")) {
            String url = imageUrlOf(img, baseUrl);
            if (url == null) {
                continue;
            }
            allUrls.add(url);
            Element container = img.closest(NON_CONTENT_SELECTOR);
            if (container != null) {
                nonContentImages[0]++;
                continue;
            }
            Element content = img.closest(CONTENT_SELECTOR);
            String where = content == null ? "整页（可能混入广告与推荐）" : signature(content);
            byContainer.computeIfAbsent(where, ignored -> new ArrayList<>()).add(url);
        }
        for (Map.Entry<String, List<String>> entry : byContainer.entrySet()) {
            List<String> urls = distinct(entry.getValue());
            if (urls.size() < 2) {
                continue;
            }
            String where = entry.getKey();
            String kind = where.startsWith("整页") ? "整页 img" : "正文图片";
            groups.add(new SourceGroup(kind, where, urls.size(), hostsOf(urls), samplesOf(urls)));
        }
    }

    /**
     * 取图片地址：src、懒加载属性、srcset 依次尝试。
     */
    private static String imageUrlOf(Element img, String baseUrl) {
        if (isJunk(img)) {
            return null;
        }
        List<String> candidates = new ArrayList<>();
        candidates.add(img.attr("src"));
        for (String attribute : LAZY_ATTRIBUTES) {
            candidates.add(img.attr(attribute));
        }
        String srcset = img.attr("srcset");
        if (StringUtils.isNotBlank(srcset)) {
            String first = StringUtils.trim(srcset.split(",")[0]);
            candidates.add(StringUtils.trim(StringUtils.substringBefore(first, " ")));
        }
        for (String candidate : candidates) {
            String url = resolveUrl(candidate, baseUrl);
            if (url != null) {
                return url;
            }
        }
        return null;
    }

    private static String resolveUrl(String raw, String baseUrl) {
        String value = StringUtils.trim(StringUtils.replace(raw, "&amp;", "&"));
        if (StringUtils.isBlank(value) || value.startsWith("data:") || value.startsWith("javascript:")) {
            return null;
        }
        try {
            String absolute;
            if (value.startsWith("http")) {
                absolute = value;
            } else {
                URI base = URI.create(StringUtils.defaultString(baseUrl, "https://example.invalid/"));
                absolute = base.resolve(value.replace(" ", "%20")).toString();
            }
            return IMAGE_URL.matcher(absolute).matches() && !JUNK_URL.matcher(absolute).find()
                    ? absolute : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 从脚本或属性文本里收集图片地址：绝对地址直接使用，相对地址按页面地址解析。
     */
    private static List<String> collectImageUrls(String text, String baseUrl) {
        List<String> urls = new ArrayList<>();
        if (StringUtils.isBlank(text)) {
            return urls;
        }
        Matcher matcher = IMAGE_URL.matcher(text);
        while (matcher.find()) {
            String url = matcher.group();
            if (!JUNK_URL.matcher(url).find()) {
                urls.add(url);
            }
        }
        Matcher relative = RELATIVE_IMAGE.matcher(text);
        while (relative.find()) {
            String resolved = resolveUrl(relative.group(1), baseUrl);
            if (resolved != null) {
                urls.add(resolved);
            }
        }
        return urls;
    }

    private static boolean isJunk(Element element) {
        String mark = element.className() + " " + element.id() + " " + element.attr("alt")
                + " " + element.attr("title");
        if (JUNK_MARK.matcher(mark).find()) {
            return true;
        }
        int width = parseSize(element.attr("width"));
        int height = parseSize(element.attr("height"));
        return (width > 0 && width < 80) || (height > 0 && height < 80);
    }

    private static int parseSize(String value) {
        try {
            return Integer.parseInt(StringUtils.trim(value));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static boolean inNonContent(Element element) {
        return element.closest(NON_CONTENT_SELECTOR) != null;
    }

    private static String signature(Element element) {
        StringBuilder signature = new StringBuilder(element.tagName());
        String id = StringUtils.trimToEmpty(element.id());
        if (!id.isEmpty()) {
            signature.append('#').append(id);
        }
        String[] classes = StringUtils.split(StringUtils.trimToEmpty(element.className()), ' ');
        if (classes != null && classes.length > 0) {
            signature.append('.').append(classes[0]);
            if (classes.length > 1) {
                signature.append('.').append(classes[1]);
            }
        }
        String type = StringUtils.trimToEmpty(element.attr("type"));
        if (!type.isEmpty()) {
            signature.append("[type=").append(type).append(']');
        }
        return StringUtils.abbreviate(signature.toString(), 80);
    }

    private static List<String> hostsOf(List<String> urls) {
        Set<String> hosts = new LinkedHashSet<>();
        for (String url : urls) {
            String host = hostOf(url);
            if (host != null) {
                hosts.add(host);
            }
            if (hosts.size() >= MAX_HOSTS_PER_GROUP) {
                break;
            }
        }
        return List.copyOf(hosts);
    }

    private static String hostOf(String url) {
        try {
            return StringUtils.lowerCase(URI.create(url).getHost());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static List<String> distinct(List<String> urls) {
        return new ArrayList<>(new LinkedHashSet<>(urls));
    }

    private static List<String> samplesOf(List<String> urls) {
        List<String> samples = new ArrayList<>();
        for (String url : urls) {
            samples.add(StringUtils.abbreviate(url, MAX_SAMPLE_CHARS));
            if (samples.size() >= MAX_SAMPLES) {
                break;
            }
        }
        return samples;
    }

    private static int priority(String kind) {
        String normalized = StringUtils.lowerCase(kind, Locale.ROOT);
        if (normalized.startsWith("内嵌")) {
            return 0;
        }
        if (normalized.startsWith("脚本图片")) {
            return 1;
        }
        if (normalized.startsWith("正文")) {
            return 2;
        }
        if (normalized.startsWith("懒加载")) {
            return 3;
        }
        if (normalized.startsWith("整页")) {
            return 4;
        }
        return 5;
    }
}
