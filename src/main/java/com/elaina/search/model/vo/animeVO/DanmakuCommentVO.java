package com.elaina.search.model.vo.animeVO;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 单条弹幕。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DanmakuCommentVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private double time;

    private int mode;

    private int color;

    private String content;
}
