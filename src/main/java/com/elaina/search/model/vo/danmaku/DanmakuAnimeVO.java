package com.elaina.search.model.vo.danmaku;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 弹幕库里的一部番剧。
 *
 * 不同来源的 id 含义不同：B 站是 season_id，弹弹play 是 animeId。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DanmakuAnimeVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String source;

    private String id;

    private String title;

    /** 第二行说明，例如年份、类型或原名 */
    private String subtitle;

    private String coverUrl;

    private String year;

    private int episodeCount;
}
