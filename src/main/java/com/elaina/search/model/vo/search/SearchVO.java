package com.elaina.search.model.vo.search;
import com.elaina.search.model.vo.content.PostVO;
import com.elaina.search.model.vo.user.UserVO;

import java.util.List;

import com.elaina.search.datasource.web.WebResult;
import com.elaina.search.model.entity.content.Picture;
import com.elaina.search.model.vo.captcha.CaptchaChallengeVO;

import lombok.Data;

/**
 * 聚合搜索结果 VO
 * 全源聚合时四类字段各填前 N 条；分类搜索时仅 dataList 有值。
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

    /**
     * 分类搜索的总条数估计（爬虫/脚本源无法拿到精确总数，
     * 采用"渐进式总数"：当前页之前的确切数 + 当前页 + 有下一页时再加一页，
     * 保证前端分页器能翻到下一页）
     */
    private Long total;

    /**
     * 本页结果中当前用户已收藏的内容键集合（"类型:键" 复合格式；未登录为 null）。
     * 后端一次 SQL 回填，避免前端逐卡片 N+1 查询
     */
    private java.util.List<String> favoritedKeys;

    /**
     * 结果质量信息（A4.2）：去重/死链条数与被降级的来源，前端据此提示用户
     */
    private SearchQualityVO quality;

    /**
     * 需要用户手动完成的验证码挑战。
     */
    private List<CaptchaChallengeVO> challenges;
}
