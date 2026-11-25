package com.elaina.search.script.doctor.pipeline.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.elaina.search.model.enums.ScriptRevisionEventTypeEnum;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 工作流节点标识测试：确保落库标识只有一个来源，并且与时间线事件类型保持一致。
 *
 * @author elaina
 */
class ScriptPipelineNodeIdTest {

    @Test
    @DisplayName("每个节点标识都能按落库值反查回枚举")
    void should_resolve_every_node_id_from_persisted_name() {
        for (ScriptPipelineNodeId nodeId : ScriptPipelineNodeId.values()) {
            assertEquals(nodeId, ScriptPipelineNodeId.fromName(nodeId.getName()));
        }
    }

    @Test
    @DisplayName("未知或空白节点标识返回 null，不静默映射到某个步骤")
    void should_return_null_for_unknown_or_blank_name() {
        assertNull(ScriptPipelineNodeId.fromName(null));
        assertNull(ScriptPipelineNodeId.fromName(""));
        assertNull(ScriptPipelineNodeId.fromName("  "));
        assertNull(ScriptPipelineNodeId.fromName("UNKNOWN"));
    }

    @Test
    @DisplayName("节点标识必须同时是合法的时间线事件类型")
    void should_match_revision_event_type() {
        for (ScriptPipelineNodeId nodeId : ScriptPipelineNodeId.values()) {
            assertNotNull(
                    ScriptRevisionEventTypeEnum.getEnumByValue(nodeId.getName()),
                    "节点 " + nodeId.getName() + " 缺少对应的时间线事件类型");
        }
    }
}
