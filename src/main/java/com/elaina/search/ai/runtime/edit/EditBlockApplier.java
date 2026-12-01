package com.elaina.search.ai.runtime.edit;

import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang3.StringUtils;

/**
 * 把内联编辑块应用到脚本原文。
 *
 * 匹配顺序与主流编码 Agent 一致：先精确匹配，再忽略行尾空白，最后忽略缩进差异。
 * 无论哪种方式，锚点必须唯一命中；命中多处宁可失败也不猜位置，
 * 因为改错一行比让模型重新输出整篇代价更大。
 *
 * 失败时不改动原文；成功时保留原文的换行风格，不做无意义的整篇格式化。
 *
 * @author elaina
 */
public final class EditBlockApplier {

    private EditBlockApplier() {
    }

    /**
     * 按顺序应用全部编辑块。
     *
     * @param original 脚本原文
     * @param blocks   编辑块，按出现顺序依次应用，后续块基于前一次的结果
     * @return 应用结果；任意一组失败、或全部块都没有产生改动时返回失败
     */
    public static EditApplyResult apply(String original, List<EditBlock> blocks) {
        if (original == null) {
            return EditApplyResult.failed("", 0, "没有可修订的上一版脚本");
        }
        if (blocks == null || blocks.isEmpty()) {
            return EditApplyResult.failed(original, 0, "输出中没有找到编辑块");
        }
        String content = normalizeNewlines(original);
        int applied = 0;
        for (int i = 0; i < blocks.size(); i++) {
            EditBlock block = blocks.get(i);
            int position = i + 1;
            if (StringUtils.isBlank(block.search())) {
                return EditApplyResult.failed(original, applied,
                        "第 " + position + " 组编辑的 SEARCH 为空");
            }
            String search = normalizeNewlines(block.search());
            String replace = normalizeNewlines(StringUtils.defaultString(block.replace()));
            if (search.equals(replace)) {
                // 原样替换不算改动：既没有修复问题，也不应该被当成应用成功
                continue;
            }
            LocateResult located = locate(content, search);
            if (located.failureReason() != null) {
                return EditApplyResult.failed(original, applied,
                        "第 " + position + " 组编辑" + located.failureReason());
            }
            content = replaceAt(content, located.match(), replace);
            applied++;
        }
        if (applied == 0 || content.equals(normalizeNewlines(original))) {
            return EditApplyResult.failed(original, 0, "编辑块没有产生任何改动");
        }
        return EditApplyResult.applied(restoreLineEndings(content, original), applied);
    }

    /**
     * 定位锚点：精确字符匹配，再按行忽略行尾空白，最后忽略缩进差异。
     */
    private static LocateResult locate(String content, String search) {
        int exact = countOccurrences(content, search);
        if (exact > 1) {
            return LocateResult.failure("的 SEARCH 片段在脚本中出现 " + exact + " 次，无法确定替换位置");
        }
        if (exact == 1) {
            int start = content.indexOf(search);
            return LocateResult.found(Match.chars(start, start + search.length()));
        }
        String[] contentLines = content.split("\n", -1);
        String[] searchLines = search.split("\n", -1);
        if (searchLines.length > contentLines.length) {
            return LocateResult.failure("的 SEARCH 片段在脚本中找不到");
        }
        List<Integer> trimmed = findWindows(contentLines, searchLines, false);
        if (trimmed.size() > 1) {
            return LocateResult.failure("的 SEARCH 片段在忽略行尾空白后仍匹配到多处，无法确定替换位置");
        }
        if (trimmed.size() == 1) {
            int startLine = trimmed.get(0);
            return LocateResult.found(Match.lines(startLine, startLine + searchLines.length, false));
        }
        List<Integer> loose = findWindows(contentLines, searchLines, true);
        if (loose.size() > 1) {
            return LocateResult.failure("的 SEARCH 片段在忽略缩进后仍匹配到多处，无法确定替换位置");
        }
        if (loose.size() == 1) {
            int startLine = loose.get(0);
            return LocateResult.found(Match.lines(startLine, startLine + searchLines.length, true));
        }
        return LocateResult.failure("的 SEARCH 片段与脚本原文不一致，无法应用");
    }

    /**
     * 窗口查找。
     *
     * @param ignoreIndent true 表示同时忽略缩进，false 只忽略行尾空白
     */
    private static List<Integer> findWindows(String[] contentLines, String[] searchLines,
                                             boolean ignoreIndent) {
        List<Integer> starts = new ArrayList<>();
        int limit = contentLines.length - searchLines.length;
        for (int start = 0; start <= limit; start++) {
            boolean matched = true;
            for (int offset = 0; offset < searchLines.length; offset++) {
                if (!sameLine(contentLines[start + offset], searchLines[offset], ignoreIndent)) {
                    matched = false;
                    break;
                }
            }
            if (matched) {
                starts.add(start);
            }
        }
        return starts;
    }

    private static boolean sameLine(String left, String right, boolean ignoreIndent) {
        String normalizedLeft = StringUtils.stripEnd(left, " \t");
        String normalizedRight = StringUtils.stripEnd(right, " \t");
        if (!ignoreIndent) {
            return normalizedLeft.equals(normalizedRight);
        }
        return normalizedLeft.strip().equals(normalizedRight.strip());
    }

    /**
     * 把编辑块写入定位到的位置。
     *
     * 精确匹配直接拼接；按行匹配时替换整段行。只有忽略缩进匹配时，
     * 才需要按原文首行缩进重排新代码，其余情况保留模型给出的缩进。
     */
    private static String replaceAt(String content, Match match, String replace) {
        if (match.isCharacterMatch()) {
            return content.substring(0, match.start()) + replace + content.substring(match.end());
        }
        String[] lines = content.split("\n", -1);
        String[] replaceLines = replace.split("\n", -1);
        List<String> merged = new ArrayList<>(lines.length + replaceLines.length);
        merged.addAll(List.of(lines).subList(0, match.startLine()));
        if (match.reindent()) {
            appendReindented(merged, replaceLines, leadingWhitespace(lines[match.startLine()]));
        } else {
            merged.addAll(List.of(replaceLines));
        }
        merged.addAll(List.of(lines).subList(match.endLine(), lines.length));
        return String.join("\n", merged);
    }

    /**
     * 按原文首行缩进重排新代码：先去掉新代码的公共缩进，再补上原位缩进。
     */
    private static void appendReindented(List<String> merged, String[] replaceLines,
                                         String baseIndent) {
        String commonIndent = commonIndent(replaceLines);
        for (String line : replaceLines) {
            if (line.isBlank()) {
                merged.add("");
            } else {
                merged.add(baseIndent
                        + line.substring(Math.min(commonIndent.length(), line.length())));
            }
        }
    }

    /**
     * 所有非空行的公共前导空白
     */
    private static String commonIndent(String[] lines) {
        String common = null;
        for (String line : lines) {
            if (line.isBlank()) {
                continue;
            }
            String indent = leadingWhitespace(line);
            common = common == null ? indent : commonPrefix(common, indent);
        }
        return common == null ? "" : common;
    }

    private static String commonPrefix(String left, String right) {
        int limit = Math.min(left.length(), right.length());
        int index = 0;
        while (index < limit && left.charAt(index) == right.charAt(index)) {
            index++;
        }
        return left.substring(0, index);
    }

    private static String leadingWhitespace(String line) {
        int index = 0;
        while (index < line.length() && (line.charAt(index) == ' ' || line.charAt(index) == '\t')) {
            index++;
        }
        return line.substring(0, index);
    }

    private static int countOccurrences(String content, String search) {
        int count = 0;
        int from = content.indexOf(search);
        while (from >= 0) {
            count++;
            from = content.indexOf(search, from + search.length());
        }
        return count;
    }

    /**
     * 原文用 CRLF 时，结果也保持 CRLF，避免编辑顺带改写整篇换行。
     */
    private static String restoreLineEndings(String content, String original) {
        if (original.contains("\r\n")) {
            return content.replace("\n", "\r\n");
        }
        return content;
    }

    private static String normalizeNewlines(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    /**
     * 锚点位置：字符匹配记录起止偏移，行匹配记录起止行号与是否需要重排缩进。
     */
    private record Match(int start, int end, int startLine, int endLine, boolean reindent) {

        boolean isCharacterMatch() {
            return startLine < 0;
        }

        static Match chars(int start, int end) {
            return new Match(start, end, -1, -1, false);
        }

        static Match lines(int startLine, int endLine, boolean reindent) {
            return new Match(-1, -1, startLine, endLine, reindent);
        }
    }

    /**
     * 定位结果：命中位置或失败原因
     */
    private record LocateResult(Match match, String failureReason) {

        static LocateResult found(Match match) {
            return new LocateResult(match, null);
        }

        static LocateResult failure(String reason) {
            return new LocateResult(null, reason);
        }
    }
}
