package com.elaina.search.model.enums;
import com.elaina.search.datasource.media.VideoDataSource;

import java.util.Arrays;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.utils.text.JsonUtils;

import lombok.Getter;

/**
 * 搜索类型枚举（数据源注册的唯一事实来源）
 *
 * @author elaina
 */
@Getter
public enum SearchTypeEnum {

    POST("post", "帖子"),
    USER("user", "用户"),
    PICTURE("picture", "图片"),
    WEB("web", "网页"),
    /**
     * 视频源：OCP 自证演示值（演示"新增数据源仅枚举加一行"），随 VideoDataSource 桩接入
     */
    VIDEO("video", "视频"),
    /**
     * 插画源（A2 脚本化多源：danbooru.js + pixiv.js，结果合并展示）
     */
    ILLUSTRATION("illustration", "插画"),
    /**
     * 图集源（A2 脚本来源：cosplaytele.js，Telegraph 图集）
     */
    ALBUM("album", "图集"),
    NOVEL("novel", "小说"),
    COMIC("comic", "漫画"),
    ANIME("anime", "番剧"),
    DRAMA("drama", "连续剧");

    private final String value;

    private final String text;

    SearchTypeEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public static SearchTypeEnum getEnumByValue(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        return Arrays.stream(values())
                .filter(type -> type.value.equals(value))
                .findFirst()
                .orElse(null);
    }

    /**
     * 校验类型合法，不合法直接抛参数异常
     */
    public static void validType(String type) {
        if (getEnumByValue(type) == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "搜索类型不合法");
        }
    }

    /**
     * 标签列表与 json 串互转的唯一入口，避免散落的字符串拼接（序列化统一走 JsonUtils）
     */
    public static String toJsonTags(java.util.List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return "[]";
        }
        return JsonUtils.toJson(tags);
    }

    public static java.util.List<String> fromJsonTags(String tagsJson) {
        if (tagsJson == null || tagsJson.isBlank()) {
            return java.util.Collections.emptyList();
        }
        return JsonUtils.toList(tagsJson, String.class);
    }
}
