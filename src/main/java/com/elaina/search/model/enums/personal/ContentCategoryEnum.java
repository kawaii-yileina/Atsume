package com.elaina.search.model.enums.personal;

import java.util.Arrays;
import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;

import lombok.Getter;

/**
 * 「我的」页使用的内容分类：收藏和观看记录共用一套分类，避免两端各写一份规则。
 *
 * 分类只负责把 {@code content_type} 归组；「其他」表示不属于任何已知类型
 * （例如网页收藏），用排除法实现，不会因为以后新增类型而从「其他」里消失。
 *
 * @author elaina
 */
@Getter
public enum ContentCategoryEnum {

    DRAMA("drama", "影视", List.of("drama")),
    ANIME("anime", "番剧", List.of("anime")),
    NOVEL("novel", "小说", List.of("novel")),
    COMIC("comic", "漫画", List.of("comic")),
    /**
     * 图集把图库里的三种类型合并展示：相册、插画、单图。
     */
    GALLERY("gallery", "图集", List.of("album", "illustration", "picture")),
    OTHER("other", "其他", List.of());

    /**
     * 所有已知类型；「其他」用它做排除。
     */
    public static final List<String> KNOWN_CONTENT_TYPES = List.of(
            "drama", "anime", "novel", "comic", "album", "illustration", "picture");

    private final String value;

    private final String text;

    private final List<String> contentTypes;

    ContentCategoryEnum(String value, String text, List<String> contentTypes) {
        this.value = value;
        this.text = text;
        this.contentTypes = contentTypes;
    }

    public static ContentCategoryEnum getEnumByValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        return Arrays.stream(values())
                .filter(category -> category.value.equals(normalized))
                .findFirst()
                .orElse(null);
    }

    /**
     * 解析前端传入的分类：空值表示「全部」，不合法值直接报参数错误，
     * 避免写错参数后静默返回全量数据。
     */
    public static ContentCategoryEnum parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        ContentCategoryEnum category = getEnumByValue(value);
        if (category == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "内容分类不合法");
        }
        return category;
    }

    /**
     * 把分类条件写到查询上；「其他」使用排除法，其余使用 IN。
     */
    public <T> void applyTo(LambdaQueryWrapper<T> wrapper, SFunction<T, ?> column) {
        if (this == OTHER) {
            wrapper.notIn(column, KNOWN_CONTENT_TYPES);
        } else {
            wrapper.in(column, contentTypes);
        }
    }
}
