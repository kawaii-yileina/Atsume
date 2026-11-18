package com.elaina.search.service.content;

import com.baomidou.mybatisplus.extension.service.IService;
import com.elaina.search.model.entity.content.PostThumb;

/**
 * 帖子点赞服务
 *
 * @author elaina
 */
public interface PostThumbService extends IService<PostThumb> {

    /**
     * 点赞/取消点赞（幂等），返回操作后是否处于点赞态
     */
    boolean doThumb(long postId, long userId);
}
