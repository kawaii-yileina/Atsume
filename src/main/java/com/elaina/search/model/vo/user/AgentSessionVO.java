package com.elaina.search.model.vo.user;

import lombok.Builder;
import lombok.Getter;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Agent 会话列表 VO
 *
 * @author elaina
 */
@Getter
@Builder
public class AgentSessionVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String sessionKey;

    private String title;

    private LocalDateTime updateTime;
}
