package com.elaina.search.model.vo;

import java.util.List;

import com.elaina.search.datasource.web.WebResult;
import com.elaina.search.model.entity.Picture;

import lombok.Data;

/**
 * 聚合搜索结果 VO
 * <p>全源聚合时四类字段各填前 N 条；分类搜索时仅 dataList 有值。</p>
 *
 * @author elaina
 */
@Data
public class SearchVO {

    /**
     * 网页搜索结果（多引擎聚合）
     */
    private List<WebResult> webList;

    private List<PostVO> postList;

    private List<UserVO> userList;

    private List<Picture> pictureList;

    /**
     * 分类搜索时的统一结果出口
     */
    private List<?> dataList;
}
