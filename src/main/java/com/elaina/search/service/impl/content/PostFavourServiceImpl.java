package com.elaina.search.service.impl.content;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.mapper.content.PostFavourMapper;
import com.elaina.search.mapper.content.PostMapper;
import com.elaina.search.model.entity.content.Post;
import com.elaina.search.model.entity.content.PostFavour;
import com.elaina.search.model.vo.content.PostVO;
import com.elaina.search.service.content.PostFavourService;
import com.elaina.search.service.content.PostService;
import com.elaina.search.service.user.UserService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 帖子收藏服务实现
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PostFavourServiceImpl extends ServiceImpl<PostFavourMapper, PostFavour> implements PostFavourService {

    private final PostService postService;

    private final UserService userService;

    private final PostMapper postMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean doFavour(long postId, long userId) {
        PostFavour existing = this.getOne(new LambdaQueryWrapper<PostFavour>()
                .eq(PostFavour::getPostId, postId)
                .eq(PostFavour::getUserId, userId));
        if (existing != null) {
            boolean removed = this.removeById(existing.getId());
            if (!removed) {
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "取消收藏失败");
            }
            postMapper.update(null, new LambdaUpdateWrapper<Post>()
                    .eq(Post::getId, postId)
                    .setSql("favour_count = GREATEST(favour_count - 1, 0)"));
            return false;
        }
        PostFavour favour = new PostFavour();
        favour.setPostId(postId);
        favour.setUserId(userId);
        try {
            this.save(favour);
        } catch (DuplicateKeyException e) {
            log.info("duplicate favour ignored, postId={}, userId={}", postId, userId);
            return true;
        }
        int updated = postMapper.update(null, new LambdaUpdateWrapper<Post>()
                .eq(Post::getId, postId)
                .setSql("favour_count = favour_count + 1"));
        if (updated != 1) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "帖子不存在");
        }
        return true;
    }

    @Override
    public IPage<PostVO> listMyFavourPostByPage(long userId, long current, long pageSize) {
        Page<PostFavour> favourPage = this.page(new Page<>(current, pageSize),
                new LambdaQueryWrapper<PostFavour>().eq(PostFavour::getUserId, userId)
                        .orderByDesc(PostFavour::getCreateTime));
        List<PostFavour> favours = favourPage.getRecords();
        IPage<PostVO> voPage = new Page<>(current, pageSize, favourPage.getTotal());
        if (CollectionUtils.isEmpty(favours)) {
            return voPage;
        }
        List<Long> postIds = favours.stream().map(PostFavour::getPostId).toList();
        Map<Long, Post> postMap = postService.listByIds(postIds).stream()
                .collect(Collectors.toMap(Post::getId, post -> post));
        List<PostVO> postVOs = favours.stream()
                .map(favour -> postMap.get(favour.getPostId()))
                .filter(Objects::nonNull)
                .map(postService::getPostVO)
                .collect(Collectors.toList());
        voPage.setRecords(postVOs);
        return voPage;
    }
}
