package com.elaina.search.service.impl.content;
import com.elaina.search.model.entity.content.Post;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.mapper.content.PostMapper;
import com.elaina.search.mapper.content.PostThumbMapper;
import com.elaina.search.model.entity.content.PostThumb;
import com.elaina.search.service.content.PostService;
import com.elaina.search.service.content.PostThumbService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 帖子点赞服务实现
 * 并发方案：记录表联合唯一索引兜底 + 帖子计数原子 SQL，杜绝"先查后改"丢更新
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PostThumbServiceImpl extends ServiceImpl<PostThumbMapper, PostThumb> implements PostThumbService {

    private final PostService postService;

    private final PostMapper postMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean doThumb(long postId, long userId) {
        PostThumb existing = this.getOne(new LambdaQueryWrapper<PostThumb>()
                .eq(PostThumb::getPostId, postId)
                .eq(PostThumb::getUserId, userId));
        if (existing != null) {
            // 已点赞 → 取消（物理删除），原子减计数
            boolean removed = this.removeById(existing.getId());
            if (!removed) {
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "取消点赞失败");
            }
            postMapper.update(null, new LambdaUpdateWrapper<com.elaina.search.model.entity.content.Post>()
                    .eq(com.elaina.search.model.entity.content.Post::getId, postId)
                    .setSql("thumb_count = GREATEST(thumb_count - 1, 0)"));
            return false;
        }
        // 未点赞 → 新增，唯一索引兜底并发重复
        PostThumb thumb = new PostThumb();
        thumb.setPostId(postId);
        thumb.setUserId(userId);
        try {
            this.save(thumb);
        } catch (DuplicateKeyException e) {
            // 并发重复点赞：另一事务已插入并计数，此处幂等返回
            log.info("duplicate thumb ignored, postId={}, userId={}", postId, userId);
            return true;
        }
        // 仅插入成功方计数，保证计数与记录一致
        int updated = postMapper.update(null, new LambdaUpdateWrapper<com.elaina.search.model.entity.content.Post>()
                .eq(com.elaina.search.model.entity.content.Post::getId, postId)
                .setSql("thumb_count = thumb_count + 1"));
        if (updated != 1) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "帖子不存在");
        }
        return true;
    }
}
