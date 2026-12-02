package com.elaina.search.ai.runtime.context;

/**
 * 按字符比例估算 token。
 *
 * 中文按约 2 字符/token，英文按约 4 字符/token；这里取偏保守的 2，
 * 让裁剪更早发生，宁可少放一点上下文也不要撞上模型窗口上限。
 *
 * @author elaina
 */
public final class CharRatioTokenEstimator implements TokenEstimator {

    /**
     * 默认每 token 字符数。
     */
    public static final int DEFAULT_CHARS_PER_TOKEN = 2;

    private final int charsPerToken;

    public CharRatioTokenEstimator() {
        this(DEFAULT_CHARS_PER_TOKEN);
    }

    public CharRatioTokenEstimator(int charsPerToken) {
        this.charsPerToken = Math.max(charsPerToken, 1);
    }

    @Override
    public int estimate(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return (text.length() + charsPerToken - 1) / charsPerToken;
    }
}
