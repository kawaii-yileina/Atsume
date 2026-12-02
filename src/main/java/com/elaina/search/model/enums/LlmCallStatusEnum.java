package com.elaina.search.model.enums;

/**
 * 模型调用终态。
 *
 * 只记录已经结束的调用：成功保存完整响应，失败保存异常类型与信息。
 * 进程在调用过程中退出时不写记录，避免留下无法收尾的中间状态。
 *
 * @author elaina
 */
public enum LlmCallStatusEnum {

    SUCCESS("SUCCESS", "成功"),

    ERROR("ERROR", "失败");

    private final String value;

    private final String text;

    LlmCallStatusEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public String getValue() {
        return value;
    }

    public String getText() {
        return text;
    }

    /**
     * 把外部传入的字符串收敛成枚举；无法识别时返回 null，由调用方决定拒绝还是忽略。
     */
    public static LlmCallStatusEnum fromValue(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        for (LlmCallStatusEnum item : values()) {
            if (item.value.equalsIgnoreCase(normalized)) {
                return item;
            }
        }
        return null;
    }
}
