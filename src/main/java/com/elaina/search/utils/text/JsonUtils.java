package com.elaina.search.utils.text;
import com.elaina.search.model.entity.user.User;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

/**
 * ClassName: JsonUtils
 * Package: com.elaina.search.utils
 * Description:
 *
 * @Author: 灰之魔女-伊蕾娜
 * @Create: 2026/9/8 16:54
 * @Version:
 */
public class JsonUtils {
    private final static ObjectMapper MAPPER = new ObjectMapper();

    static {
        // 配置 ObjectMapper
        MAPPER.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        MAPPER.configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false);
        MAPPER.registerModule(new JavaTimeModule()); // 支持 Java 8 时间类型
        MAPPER.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    private JsonUtils() {
        // 私有构造器，防止实例化
    }

    /**
     * 将对象转换为 JSON 字符串（紧凑格式）。
     *
     * @param object 要转换的对象
     * @return JSON 字符串
     */
    public static String toJson(Object object) {
        return toJson(object, false);
    }

    /**
     * 将对象转换为 JSON 字符串，可选择是否格式化（美化输出）。
     *
     * @param object 要转换的对象
     * @param pretty 是否格式化输出（true 表示缩进美化，false 表示紧凑输出）
     * @return JSON 字符串
     */
    public static String toJson(Object object, boolean pretty) {
        try {
            if (pretty) {
                return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(object);
            } else {
                return MAPPER.writeValueAsString(object);
            }
        } catch (JsonProcessingException e) {
            throw new RuntimeException("对象转 JSON 失败", e);
        }
    }

    /**
     * 将 JSON 字符串反序列化为指定类型的对象。
     *
     * @param json  JSON 字符串
     * @param clazz 目标类型
     * @param <T>   泛型类型
     * @return 反序列化后的对象
     */
    public static <T> T fromJson(String json, Class<T> clazz) {
        try {
            return MAPPER.readValue(json, clazz);
        } catch (IOException e) {
            throw new RuntimeException("JSON 转对象失败", e);
        }
    }

    /**
     * 将 JSON 字符串反序列化为复杂类型（如 List<User>、Map<String, Object> 等）。
     * 使用 TypeReference 指定泛型类型。
     *
     * @param json          JSON 字符串
     * @param typeReference 类型引用，例如 new TypeReference<List<User>>() {}
     * @param <T>           泛型类型
     * @return 反序列化后的对象
     */
    public static <T> T fromJson(String json, TypeReference<T> typeReference) {
        try {
            return MAPPER.readValue(json, typeReference);
        } catch (IOException e) {
            throw new RuntimeException("JSON 转复杂类型失败", e);
        }
    }

    /**
     * 将 JSON 字符串转换为 List 集合。
     *
     * @param json    JSON 数组字符串
     * @param element 元素类型
     * @param <T>     元素类型
     * @return 元素列表
     */
    public static <T> List<T> toList(String json, Class<T> element) {
        try {
            return MAPPER.readValue(json, MAPPER.getTypeFactory().constructCollectionType(List.class, element));
        } catch (IOException e) {
            throw new RuntimeException("JSON 转 List 失败", e);
        }
    }

    /**
     * 将 JSON 字符串转换为 Map 集合。
     *
     * @param json   JSON 对象字符串
     * @param key   键类型
     * @param value 值类型
     * @param <K>   键泛型
     * @param <V>   值泛型
     * @return 键值对 Map
     */
    public static <K, V> Map<K, V> toMap(String json, Class<K> key, Class<V> value) {
        try {
            return MAPPER.readValue(json, MAPPER.getTypeFactory().constructMapType(Map.class, key, value));
        } catch (IOException e) {
            throw new RuntimeException("JSON 转 Map 失败", e);
        }
    }

    /**
     * 将 JSON 字符串解析为 JsonNode 树，便于动态访问。
     *
     * @param json JSON 字符串
     * @return JsonNode 根节点
     */
    public static JsonNode readTree(String json) {
        try {
            return MAPPER.readTree(json);
        } catch (IOException e) {
            throw new RuntimeException("JSON 解析为树失败", e);
        }
    }

    /**
     * 从 InputStream 读取 JSON 并反序列化为指定类型。
     *
     * @param inputStream 输入流
     * @param clazz       目标类型
     * @param <T>         泛型类型
     * @return 反序列化后的对象
     */
    public static <T> T fromJson(InputStream inputStream, Class<T> clazz) {
        try {
            return MAPPER.readValue(inputStream, clazz);
        } catch (IOException e) {
            throw new RuntimeException("从输入流读取 JSON 失败", e);
        }
    }

    /**
     * 获取底层的 ObjectMapper 实例，以便进行更自定义的配置或操作。
     *
     * @return ObjectMapper 实例
     */
    public static ObjectMapper getMapper() {
        return MAPPER;
    }


}
