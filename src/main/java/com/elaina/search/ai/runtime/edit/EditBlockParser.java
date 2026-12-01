package com.elaina.search.ai.runtime.edit;

import java.util.ArrayList;
import java.util.List;

import com.elaina.search.utils.security.ThinkTagUtils;

import org.apache.commons.lang3.StringUtils;

/**
 * 解析模型输出中的内联编辑块。
 *
 * 使用与 Cline、Roo 相同的 SEARCH/REPLACE 标记，因为它在各家模型上都被训练过；
 * 解析按行进行，容忍代码块包裹和标记前后空白。
 *
 * 任何未闭合的块（缺少分隔或结束标记、块内又出现起始标记）都让整份输出判为不完整：
 * 此时只应用前面的完整块会产出半新半旧的脚本，调用方应回退到整篇重写。
 *
 * @author elaina
 */
public final class EditBlockParser {

    private EditBlockParser() {
    }

    /**
     * 解析结果。
     *
     * @param blocks     完整且可应用的编辑块，按出现顺序
     * @param incomplete 输出中存在未闭合的块，说明内容被截断或格式已损坏
     */
    public record ParseResult(List<EditBlock> blocks, boolean incomplete) {

        static ParseResult empty() {
            return new ParseResult(List.of(), false);
        }

        static ParseResult incomplete(List<EditBlock> blocks) {
            return new ParseResult(List.copyOf(blocks), true);
        }
    }

    /**
     * 从模型输出中提取编辑块。
     *
     * @param raw 模型原始输出
     * @return 解析结果；没有块的正常输出返回空列表且 incomplete=false
     */
    public static ParseResult parse(String raw) {
        String text = ThinkTagUtils.stripLeadingThinkBlock(raw);
        if (StringUtils.isBlank(text)) {
            return ParseResult.empty();
        }
        String[] lines = normalizeNewlines(text).split("\n", -1);
        List<EditBlock> blocks = new ArrayList<>();
        int index = 0;
        while (index < lines.length) {
            if (!isStart(lines[index])) {
                index++;
                continue;
            }
            Read read = readBlock(lines, index);
            if (read.incomplete()) {
                return ParseResult.incomplete(blocks);
            }
            if (StringUtils.isBlank(read.block().search())) {
                // 空锚点无法定位，按格式错误处理，避免静默跳过留下未修复的脚本
                return ParseResult.incomplete(blocks);
            }
            blocks.add(read.block());
            index = read.nextIndex();
        }
        return new ParseResult(List.copyOf(blocks), false);
    }

    /**
     * 读取一个从起始标记开始的编辑块。
     *
     * 遇到下一个起始标记说明当前块缺少结束标记，整体判为不完整，不再往后拼接。
     */
    private static Read readBlock(String[] lines, int startIndex) {
        StringBuilder search = new StringBuilder();
        StringBuilder replace = new StringBuilder();
        boolean inReplace = false;
        for (int i = startIndex + 1; i < lines.length; i++) {
            String line = lines[i];
            if (isStart(line)) {
                return Read.unclosed();
            }
            if (!inReplace && isSeparator(line)) {
                inReplace = true;
                continue;
            }
            if (inReplace && isEnd(line)) {
                return Read.found(new EditBlock(search.toString(), replace.toString()), i + 1);
            }
            appendLine(inReplace ? replace : search, line);
        }
        return Read.unclosed();
    }

    private static boolean isStart(String line) {
        return EditBlockFormat.SEARCH_START.equals(line.strip());
    }

    private static boolean isEnd(String line) {
        return EditBlockFormat.REPLACE_END.equals(line.strip());
    }

    private static boolean isSeparator(String line) {
        return EditBlockFormat.SEPARATOR_LINE.matcher(line.strip()).matches();
    }

    private static void appendLine(StringBuilder builder, String line) {
        if (builder.length() > 0) {
            builder.append('\n');
        }
        builder.append(line);
    }

    private static String normalizeNewlines(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    /**
     * 一次块读取的结果：完整块与下一行位置，或未闭合标记。
     */
    private record Read(EditBlock block, int nextIndex, boolean incomplete) {

        static Read found(EditBlock block, int nextIndex) {
            return new Read(block, nextIndex, false);
        }

        static Read unclosed() {
            return new Read(null, -1, true);
        }
    }
}
