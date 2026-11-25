package com.elaina.search.model.vo.danmaku;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 弹幕库里的一集。
 *
 * B 站用 cid 取弹幕，弹弹play 用 episodeId 取弹幕。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DanmakuEpisodeVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 从 1 开始的集号 */
    private int index;

    private String title;

    private String id;

    /** 时长（秒），未知时为 0 */
    private int durationSeconds;
}
