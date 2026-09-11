package com.elaina.search.model.vo;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/**
 * 生效脚本源视图（A4.1）：不返回脚本全文，避免无谓泄露
 *
 * @author elaina
 */
@Getter
@Builder
public class ScriptSourceVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String scriptName;

    private String searchType;

    private String displayName;

    private String description;

    private String sourceUrl;

    private Long ownerUserId;

    private String visibility;

    private String status;

    private Boolean requiresAuth;

    private Integer failureCount;

    private LocalDateTime lastReloadTime;

    private LocalDateTime createTime;
}
