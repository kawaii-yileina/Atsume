package com.elaina.search.ai.runtime.spill;

import org.apache.commons.lang3.StringUtils;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 落盘文件回读工具：模型在工具结果被截断后，按需分页取回完整内容。
 *
 * 只读落盘目录，单次返回长度由 {@link SpillProperties#getMaxReadChars()} 限制。
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class SpillReadTool {

    /**
     * 工具名；探查阶段按这个名字筛选可用工具。
     */
    public static final String TOOL_NAME = "readSpill";

    private final SpillStore spillStore;

    @Tool(name = TOOL_NAME, value = "分页读取被截断的工具结果原文；path 来自工具结果里的省略提示，offset 从 0 开始")
    public String readSpill(@P("落盘文件路径") String path,
                            @P("起始字符偏移，首次传 0") Integer offset,
                            @P("本次读取字符数；留空使用默认值") Integer limit) {
        int start = offset == null ? 0 : Math.max(offset, 0);
        int size = limit == null ? 4_000 : limit;
        try {
            SpillReadResult result = spillStore.read(StringUtils.trimToEmpty(path), start, size);
            StringBuilder text = new StringBuilder();
            text.append("落盘内容：总字符数=").append(result.totalChars())
                    .append("，本次 offset=").append(start)
                    .append("，返回字符数=").append(result.content().length()).append('\n');
            text.append(result.content());
            if (result.nextOffset() >= 0) {
                text.append("\n[next=").append(result.nextOffset()).append("]");
            } else {
                text.append("\n[已到文件末尾]");
            }
            return text.toString();
        } catch (RuntimeException e) {
            return "读取失败：" + e.getMessage() + "。请不要使用猜测的路径，只读取工具结果里给出的路径。";
        }
    }
}
