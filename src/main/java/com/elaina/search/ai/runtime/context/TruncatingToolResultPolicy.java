package com.elaina.search.ai.runtime.context;

import com.elaina.search.ai.runtime.spill.SpillStore;

import org.apache.commons.lang3.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 默认工具结果策略：短结果原样返回，长结果保留头尾并把完整内容落盘。
 *
 * 只保留头尾是为了让模型仍能看到返回结构的开头和结尾（例如 JSON 的字段和收尾），
 * 中间大段内容通过落盘路径按需回读，避免一次性撑爆上下文。
 *
 * @author elaina
 */
@Slf4j
@Component
public class TruncatingToolResultPolicy implements ToolResultPolicy {

    private final ToolResultProperties properties;

    private final SpillStore spillStore;

    public TruncatingToolResultPolicy(ToolResultProperties properties, SpillStore spillStore) {
        this.properties = properties;
        this.spillStore = spillStore;
    }

    @Override
    public ToolResult apply(ToolResultRequest request) {
        if (request == null) {
            return ToolResult.untouched("");
        }
        String content = request.content() == null ? "" : request.content();
        int maxChars = Math.max(properties.getMaxChars(), 50);
        if (content.length() <= maxChars) {
            return ToolResult.untouched(content);
        }

        int head = clamp(properties.getHeadChars(), 1, maxChars - 1);
        int tail = clamp(properties.getTailChars(), 0, maxChars - head);
        String spillPath = null;
        if (properties.isSpillEnabled() && spillStore != null) {
            spillPath = spillStore.store(request.scope(), request.toolName(), content);
        }

        String omitted = buildOmittedMarker(content.length() - head - tail, spillPath);
        String merged = content.substring(0, head) + omitted
                + (tail > 0 ? content.substring(content.length() - tail) : "");
        log.debug("tool result truncated, tool={}, original={}, kept={}, spill={}",
                request.toolName(), content.length(), merged.length(), spillPath);
        return new ToolResult(merged, true, spillPath);
    }

    private String buildOmittedMarker(int omittedChars, String spillPath) {
        StringBuilder marker = new StringBuilder("\n\n[... 已省略 ")
                .append(Math.max(omittedChars, 0)).append(" 字符");
        if (StringUtils.isNotBlank(spillPath)) {
            marker.append("，完整内容：").append(spillPath)
                    .append("，可用 readSpill 分页读取");
        } else {
            marker.append("，完整内容未落盘");
        }
        return marker.append(" ...]\n\n").toString();
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(value, Math.max(max, min)));
    }
}
