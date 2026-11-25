package com.elaina.search.service.work;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Bangumi 标签归类。
 *
 * Bangumi 的标签是用户自行填写的，同一批数据里混着题材、来源、地区和载体，
 * 直接全丢给前端会变成几十个并列按钮。这里把它拆成「题材 / 来源 / 地区」三组，
 * 只用于发现页的筛选和卡片展示。
 *
 * 载体标签（TV、WEB、MV）不参与分组：它们描述的是发行形式，不是内容偏好，
 * 放送表本身已经包含这些条目，用户用题材和地区筛选即可。
 *
 * 认不出的标签归到题材组，这样上游新增题材时不用改代码就能出现在筛选里。
 *
 * @author elaina
 */
public final class AnimeTagCategories {

    private static final Set<String> REGION_TAGS = Set.of(
            "日本", "中国", "美国", "法国", "韩国", "欧美",
            "台湾", "香港", "英国", "泰国", "加拿大", "澳大利亚");

    private static final Set<String> SOURCE_TAGS = Set.of(
            "漫画改", "小说改", "原创", "游戏改", "真人改", "动画改");

    private static final Set<String> CARRIER_TAGS = Set.of("TV", "WEB", "MV");

    private AnimeTagCategories() {
    }

    /**
     * 按统一口径拆分标签，保持接口返回的原始顺序，方便卡片优先展示第一个题材。
     */
    public static TagGroups split(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return new TagGroups(List.of(), List.of(), List.of());
        }
        List<String> genres = new ArrayList<>();
        List<String> sources = new ArrayList<>();
        List<String> regions = new ArrayList<>();
        for (String tag : tags) {
            if (tag == null || tag.isBlank() || CARRIER_TAGS.contains(tag)) {
                continue;
            }
            if (REGION_TAGS.contains(tag)) {
                addOnce(regions, tag);
            } else if (SOURCE_TAGS.contains(tag)) {
                addOnce(sources, tag);
            } else {
                addOnce(genres, tag);
            }
        }
        return new TagGroups(List.copyOf(genres), List.copyOf(sources), List.copyOf(regions));
    }

    private static void addOnce(List<String> target, String value) {
        if (!target.contains(value)) {
            target.add(value);
        }
    }

    /**
     * 拆分后的三组标签，均可能为空。
     */
    public record TagGroups(List<String> genres, List<String> sources, List<String> regions) {
    }
}
