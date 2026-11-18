package com.elaina.search.datasource.media;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.datasource.SearchQuery;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.model.vo.content.PostVO;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 视频数据源占位：当前未接入视频站，返回空页验证聚合链路的降级与扩展点。
 * 后续接入时只新增实现逻辑，不需要修改注册器、门面或既有数据源。
 *
 * @author elaina
 */
@Component
@Slf4j
public class VideoDataSource implements TypedDataSource<PostVO> {

    @Override
    public String getType() {
        return "video";
    }

    @Override
    public IPage<PostVO> doSearch(SearchQuery query) {
        log.debug("video datasource not connected yet, keyword length={}, page={}",
                query.searchText().length(), query.pageNum());
        // 总数固定为 0：视频源当前没有上游数据，明确告诉前端没有下一页，
        // 避免分页器按“还有更多”反复请求空页。
        Page<PostVO> emptyPage = new Page<>(query.pageNum(), query.pageSize(), 0);
        emptyPage.setRecords(java.util.List.of());
        return emptyPage;
    }
}
