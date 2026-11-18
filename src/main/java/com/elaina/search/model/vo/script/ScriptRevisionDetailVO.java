package com.elaina.search.model.vo.script;

import java.io.Serializable;
import java.util.List;

import lombok.Builder;
import lombok.Getter;

/**
 * 脚本修订详情视图（A4.1）：修订内容/报告 + 全链路审计事件
 *
 * @author elaina
 */
@Getter
@Builder
public class ScriptRevisionDetailVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private ScriptRevisionVO revision;

    private List<ScriptRevisionEventVO> events;
}
