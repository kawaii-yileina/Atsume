package com.elaina.search.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;
import com.elaina.search.model.entity.Post;
import com.elaina.search.model.entity.PostFavour;
import com.elaina.search.model.vo.PostVO;

/**
 * 帖子收藏服务
 *
 * @author elaina
 */
public interface PostFavourService extends IService<PostFavour> {

    /**
     * 收藏/取消收藏（幂等），返回操作后是否处于收藏态
     */
    boolean doFavour(long postId, long userId);

    /**
     * 我收藏的帖子分页
     */
    IPage<PostVO> listMyFavourPostByPage(long userId, long current, long pageSize);
}
