package com.elaina.search.model.vo.discover;

import java.io.Serializable;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 发现页往季番剧视图。
 *
 * 年份由前端多选后合并请求，因此除了条目本身，还要告诉前端哪些年份没取到、
 * 一共有哪些年份可选。失败年份单独列出，避免一个年份失败就把整页变成错误页。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DiscoverArchiveFeedVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 本次返回数据里最近一次抓取的时间。
     */
    private String updatedAt;

    /**
     * 有年份使用了过期缓存时为 true。
     */
    private boolean stale;

    /**
     * 部分年份失败时的可读说明；全部失败时前端用 items 为空来区分。
     */
    private String error;

    private List<DiscoverAnimeVO> items;

    /**
     * 本次每个年份实际覆盖的页数，前端点「显示更多」时在此基础上加一页。
     */
    private int pages;

    /**
     * 是否还有更多年份数据可以继续加载。
     */
    private boolean hasMore;

    /**
     * 本次没有取到数据的年份，升序。
     */
    private List<Integer> failedYears;

    /**
     * 可选年份，从去年往前到最早年份，降序。
     */
    private List<Integer> availableYears;
}
