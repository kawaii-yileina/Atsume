package com.elaina.search.ai.runtime.edit;

import java.util.regex.Pattern;

/**
 * 内联编辑块的协议常量。
 *
 * 提示词按同一组标记生成，解析器按同一组标记识别；两边共用常量，
 * 避免只改一处导致编辑静默失效、退化成整篇重写。
 *
 * @author elaina
 */
public final class EditBlockFormat {

    /**
     * 编辑块起始标记
     */
    public static final String SEARCH_START = "<<<<<<< SEARCH";

    /**
     * SEARCH 与 REPLACE 的分隔标记
     */
    public static final String SEPARATOR = "=======";

    /**
     * 编辑块结束标记
     */
    public static final String REPLACE_END = ">>>>>>> REPLACE";

    /**
     * 分隔行；模型偶尔会多写几个等号，允许 5 个以上
     */
    public static final Pattern SEPARATOR_LINE = Pattern.compile("^={5,}$");

    private EditBlockFormat() {
    }
}
