package com.elaina.search.model.vo.animeVO;

import java.io.Serializable;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 弹幕查询结果。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DanmakuResultVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private boolean enabled;

    private String message;

    private List<DanmakuCommentVO> comments;
}
