package com.elaina.search.utils;
import com.elaina.search.utils.security.ThinkTagUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 推理模型内联 think 块剥离测试（P0-2）
 *
 * @author elaina
 */
class ThinkTagUtilsTest {

    @Test
    @DisplayName("完整 think 块被剥离，保留其后正文")
    void should_strip_complete_leading_think_block() {
        assertEquals("你好", ThinkTagUtils.stripLeadingThinkBlock("<think>推理中</think>\n你好"));
        assertEquals("答", ThinkTagUtils.stripLeadingThinkBlock("  <think>a</think>  答"));
    }

    @Test
    @DisplayName("未闭合的起始 think 块视为正文未生成，直接丢弃")
    void should_drop_unclosed_leading_think_block() {
        assertEquals("", ThinkTagUtils.stripLeadingThinkBlock("<think>推理中未闭合"));
    }

    @Test
    @DisplayName("正文中间出现的 think 标签不动")
    void should_keep_mid_content_think_tag() {
        assertEquals("正文 <think>x</think>", ThinkTagUtils.stripLeadingThinkBlock("正文 <think>x</think>"));
    }

    @Test
    @DisplayName("流式剥离器在判定前先缓冲，闭合后仅放出正文")
    void should_buffer_before_decision_in_streaming() {
        ThinkTagUtils.LeadingThinkTagStripper stripper = new ThinkTagUtils.LeadingThinkTagStripper();
        assertEquals("", stripper.push("<thi"));
        assertEquals("", stripper.push("nk>"));
        assertEquals("", stripper.push("推理"));
        assertEquals("答", stripper.push("</think>答"));
        assertEquals("", stripper.flush());
    }

    @Test
    @DisplayName("非 think 开头的流式内容原样放出")
    void should_passthrough_non_think_stream() {
        ThinkTagUtils.LeadingThinkTagStripper stripper = new ThinkTagUtils.LeadingThinkTagStripper();
        assertEquals("你好", stripper.push("你好"));
        assertEquals("世界", stripper.push("世界"));
    }
}
