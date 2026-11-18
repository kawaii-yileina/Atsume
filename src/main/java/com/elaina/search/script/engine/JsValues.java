package com.elaina.search.script.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.graalvm.polyglot.Value;

/**
 * GraalVM Value → Java 原生集合/标量的受控转换
 * 不做深度映射为宿主对象，仅生成纯 Java 数据，防止脚本结果携带可执行引用。
 *
 * @author elaina
 */
public final class JsValues {

    /**
     * 最大嵌套深度（防止脚本构造循环引用打爆转换）
     */
    private static final int MAX_DEPTH = 6;

    /**
     * 单个数组/对象的最大成员数
     */
    private static final int MAX_MEMBERS = 1024;

    private JsValues() {
    }

    /**
     * 递归转换，超限成员/深度直接丢弃（不抛错，可用性优先）
     */
    public static Object toJava(Value value) {
        return toJava(value, 0);
    }

    private static Object toJava(Value value, int depth) {
        if (value == null || depth > MAX_DEPTH) {
            return null;
        }
        if (value.isNull()) {
            return null;
        }
        if (value.isBoolean()) {
            return value.asBoolean();
        }
        if (value.isNumber()) {
            // 统一转 long/double，避免 Long/Integer 混用导致的下游类型混乱
            return value.fitsInInt() ? value.asInt() : value.asDouble();
        }
        if (value.isString()) {
            return value.asString();
        }
        if (value.hasArrayElements()) {
            long size = Math.min(value.getArraySize(), MAX_MEMBERS);
            List<Object> list = new ArrayList<>((int) size);
            for (long i = 0; i < size; i++) {
                list.add(toJava(value.getArrayElement(i), depth + 1));
            }
            return list;
        }
        if (value.hasMembers()) {
            Map<String, Object> map = new LinkedHashMap<>();
            for (String key : value.getMemberKeys()) {
                if (map.size() >= MAX_MEMBERS) {
                    break;
                }
                map.put(key, toJava(value.getMember(key), depth + 1));
            }
            return map;
        }
        // 宿主对象/函数等一律降级为字符串描述，绝不透传
        return String.valueOf(value);
    }
}
