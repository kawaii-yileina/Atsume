package com.elaina.search.datasource.community;
import com.elaina.search.datasource.SearchQuery;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.model.dto.user.UserQueryRequest;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.model.entity.user.User;
import com.elaina.search.model.vo.user.UserVO;
import com.elaina.search.service.user.UserService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 用户数据源（适配器模式）
 * 适配动机：用户存储在 MySQL（未入 ES），检索走 QueryWrapper 模糊匹配，
 * 与统一搜索接口异构，由本类适配。普通访客只能搜到脱敏后的用户信息（VO 出参保证）。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class UserDataSource implements TypedDataSource<UserVO> {

    private final UserService userService;

    @Override
    public String getType() {
        return "user";
    }

    @Override
    public IPage<UserVO> doSearch(SearchQuery query) {
        // 默认用户表受控查询（queryRequest=null 的登录场景由通用库权限约束，查询不到）
        com.elaina.search.model.dto.user.UserQueryRequest queryRequest =
                new com.elaina.search.model.dto.user.UserQueryRequest();
        queryRequest.setUserName(query.searchText());
        queryRequest.setCurrent(query.pageNum());
        queryRequest.setPageSize(query.pageSize());
        IPage<User> userPage = userService.pageUsers(queryRequest, null);
        return userService.getUserVOPage(userPage);
    }
}
