package com.elaina.search.model.vo.danmaku;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 弹幕源信息。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DanmakuSourceVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** bilibili / dandan */
    private String id;

    private String name;

    private boolean enabled;

    /** 未启用时的中文原因，启用时为空 */
    private String message;
}
