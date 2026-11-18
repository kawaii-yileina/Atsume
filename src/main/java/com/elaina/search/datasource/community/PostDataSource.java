package com.elaina.search.datasource.community;
import com.elaina.search.datasource.DataSource;
import com.elaina.search.datasource.SearchQuery;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.model.enums.SearchTypeEnum;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.dto.post.PostQueryRequest;
import com.elaina.search.model.entity.content.Post;
import com.elaina.search.model.vo.content.PostVO;
import com.elaina.search.service.content.PostService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 帖子数据源（适配器模式）
 * 适配动机：PostService 的检索方法签名（PostQueryRequest）与统一搜索接口不一致，
 * 本类将其适配为 DataSource 规范，门面无需感知帖子域的查询细节。
 *
 * 职责边界：仅做"统一签名 → 帖子域查询"的翻译，不含任何业务逻辑（SRP）。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class PostDataSource implements TypedDataSource<PostVO> {

    private final PostService postService;

    @Override
    public String getType() {
        // 与 SearchTypeEnum.POST.value 一致，注册器据此自动发现
        return "post";
    }

    @Override
    public IPage<PostVO> doSearch(SearchQuery query) {
        PostQueryRequest queryRequest = new PostQueryRequest();
        queryRequest.setSearchText(query.searchText());
        queryRequest.setCurrent(query.pageNum());
        queryRequest.setPageSize(query.pageSize());
        // 走 ES 全文检索（M3 已实现），数据源只做签名适配
        IPage<Post> postPage = postService.searchFromEs(queryRequest);
        return postService.getPostVOPage(postPage);
    }
}
