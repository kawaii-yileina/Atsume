package com.elaina.search.model.vo.animeVO;

import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Bangumi 标签及其使用人数。
 *
 * 标签计数用于详情页按热度展示全部标签，数字只作为权重提示，不参与筛选。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AnimeTagVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String name;

    private int count;
}
