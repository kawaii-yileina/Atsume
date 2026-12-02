package com.elaina.search.script.doctor.profile;

import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;

/**
 * 站点结构画像。
 *
 * 探查阶段把观察到的页面结构压缩成这组字段，生成阶段只读画像，不再接触原始 HTML。
 * 所有字段都是可验证事实；探查没有拿到证据时统一写 {@link #UNCONFIRMED}，禁止模型补猜。
 *
 * @param siteName         站点名称
 * @param baseUrl          站点根地址
 * @param searchEntry      已确认可用的关键词搜索地址（保留真实参数名）
 * @param listPageUrl      能返回条目列表的真实地址（含关键词占位示例）
 * @param listItemSelector 列表项选择器或接口字段路径
 * @param paginationPattern 分页方式（页码、偏移、游标或接口参数）
 * @param detailPagePattern 详情页链接规则
 * @param detailImageSource 详情页图片来源，按优先级列出并附数量与位置
 * @param imageHosts       详情页真实图片所在域名
 * @param imageUrlPattern  图片或封面地址规则
 * @param apiEndpoint      可用的 JSON 接口及关键字段
 * @param challengeEvidence 人机验证、登录墙或反爬证据
 * @param failureEvidence  实际遇到的失败状态码与地址
 * @author elaina
 */
public record SiteProfile(String siteName, String baseUrl, String searchEntry, String listPageUrl,
                          String listItemSelector, String paginationPattern,
                          String detailPagePattern, String detailImageSource, String imageHosts,
                          String imageUrlPattern, String apiEndpoint,
                          String challengeEvidence, String failureEvidence) {

    /**
     * 探查没有拿到证据时的统一占位；生成阶段看到它必须停止推断。
     */
    public static final String UNCONFIRMED = "未确认";

    private static final String[] FIELD_LABELS = {
            "站点名称", "站点根地址", "搜索入口", "列表页", "列表项选择器", "分页方式",
            "详情页规则", "详情页图片来源", "图片域名", "图片地址规则", "JSON 接口",
            "反爬与验证码证据", "失败与状态码"
    };

    public SiteProfile {
        siteName = normalize(siteName);
        baseUrl = normalize(baseUrl);
        searchEntry = normalize(searchEntry);
        listPageUrl = normalize(listPageUrl);
        listItemSelector = normalize(listItemSelector);
        paginationPattern = normalize(paginationPattern);
        detailPagePattern = normalize(detailPagePattern);
        detailImageSource = normalize(detailImageSource);
        imageHosts = normalize(imageHosts);
        imageUrlPattern = normalize(imageUrlPattern);
        apiEndpoint = normalize(apiEndpoint);
        challengeEvidence = normalize(challengeEvidence);
        failureEvidence = normalize(failureEvidence);
    }

    /**
     * 是否至少有一条可验证事实；全为占位说明探查没有产出，生成没有意义。
     */
    public boolean hasEvidence() {
        return values().anyMatch(value -> !UNCONFIRMED.equals(value));
    }

    /**
     * 渲染为生成指令中的画像文本。
     *
     * 每个字段单独限长，保证总长度受控的同时不丢掉字段名：
     * 只截断整段文本会让后面的字段（常常是接口和失败证据）彻底消失。
     * 标题和各字段标签也计入上限，返回值不会超过 maxChars。
     *
     * @param maxChars 画像正文允许的最大字符数
     */
    public String toPromptText(int maxChars) {
        int limit = Math.max(maxChars, FIELD_LABELS.length * 20);
        String header = "站点画像（只包含探查确认过的事实；标为「" + UNCONFIRMED
                + "」的字段不要臆造）：";
        // 每个字段固定占 "\n- 标签："，先把这部分从总预算里扣掉，再平分给字段值
        int overhead = header.length();
        for (String label : FIELD_LABELS) {
            overhead += 2 + label.length() + 1;
        }
        int valueBudget = Math.max(limit - overhead, FIELD_LABELS.length * 8);
        int perField = Math.max(8, valueBudget / FIELD_LABELS.length);
        StringBuilder text = new StringBuilder(header);
        for (int index = 0; index < FIELD_LABELS.length; index++) {
            text.append('\n').append("- ").append(FIELD_LABELS[index]).append('：')
                    .append(StringUtils.abbreviate(fieldAt(index), perField));
        }
        String rendered = text.toString();
        return rendered.length() <= limit ? rendered : StringUtils.abbreviate(rendered, limit);
    }

    private String fieldAt(int index) {
        return switch (index) {
            case 0 -> siteName;
            case 1 -> baseUrl;
            case 2 -> searchEntry;
            case 3 -> listPageUrl;
            case 4 -> listItemSelector;
            case 5 -> paginationPattern;
            case 6 -> detailPagePattern;
            case 7 -> detailImageSource;
            case 8 -> imageHosts;
            case 9 -> imageUrlPattern;
            case 10 -> apiEndpoint;
            case 11 -> challengeEvidence;
            case 12 -> failureEvidence;
            default -> throw new IllegalArgumentException("未知的画像字段下标: " + index);
        };
    }

    /**
     * 统一为单行文本，避免模型把换行和多余空白带进上下文。
     */
    private static String normalize(String value) {
        String collapsed = StringUtils.trimToEmpty(value).replaceAll("\\s+", " ");
        return StringUtils.isBlank(collapsed) ? UNCONFIRMED : collapsed;
    }

    private Stream<String> values() {
        return Stream.of(siteName, baseUrl, searchEntry, listPageUrl, listItemSelector,
                paginationPattern, detailPagePattern, detailImageSource, imageHosts,
                imageUrlPattern, apiEndpoint, challengeEvidence, failureEvidence);
    }
}
