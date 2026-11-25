package com.elaina.search.model.vo.script;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/**
 * 脚本源码历史视图：列表不带全文，详情才带，避免一次拉几十份源码。
 *
 * @author elaina
 */
@Getter
@Builder
public class ScriptSourceHistoryVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private Long sourceId;

    private String scriptName;

    private String note;

    private LocalDateTime createTime;

    /**
     * 仅详情接口返回；列表接口为 null
     */
    private String content;
}
