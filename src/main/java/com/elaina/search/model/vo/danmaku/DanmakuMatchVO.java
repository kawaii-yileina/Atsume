package com.elaina.search.model.vo.danmaku;

import java.io.Serializable;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 自动匹配弹幕源的结果。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DanmakuMatchVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String source;

    private DanmakuAnimeVO anime;

    private List<DanmakuEpisodeVO> episodes;

    /** 与当前播放集对应的分集下标，从 0 开始；-1 表示没对上 */
    private int matchedEpisodeIndex;

    /** 自动匹配使用的说明，失败时给用户看原因 */
    private String message;
}
