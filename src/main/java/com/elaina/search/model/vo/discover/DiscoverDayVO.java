package com.elaina.search.model.vo.discover;

import java.io.Serializable;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 放送表里的一天。
 *
 * weekday 用 1 到 7 表示周一到周日，和 java.time.DayOfWeek 一致，
 * 前端不再重复做中文映射。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DiscoverDayVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private int weekday;

    private List<DiscoverAnimeVO> items;
}
