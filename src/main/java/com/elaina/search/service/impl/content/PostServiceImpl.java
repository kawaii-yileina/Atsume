package com.elaina.search.service.impl.content;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HtmlUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.config.app.SyncProperties;
import com.elaina.search.manager.SensitiveWordManager;
import com.elaina.search.mapper.content.PostMapper;
import com.elaina.search.model.dto.post.PostEsDTO;
import com.elaina.search.model.dto.post.PostQueryRequest;
import com.elaina.search.model.dto.post.PostUpdateRequest;
import com.elaina.search.model.entity.content.Post;
import com.elaina.search.model.entity.user.User;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.model.vo.content.PostVO;
import com.elaina.search.service.content.PostEsService;
import com.elaina.search.service.content.PostService;
import com.elaina.search.service.user.UserService;
import com.elaina.search.utils.content.PostContentSanitizer;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 帖子服务实现
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PostServiceImpl extends ServiceImpl<PostMapper, Post> implements PostService {

    private final UserService userService;

    private final SensitiveWordManager sensitiveWordManager;

    private final PostEsService postEsService;

    private final SyncProperties syncProperties;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public long doPostUpdate(PostUpdateRequest updateRequest, LoginUserVO loginUser) {
        boolean isAdd = updateRequest.getId() == null;
        String title = sanitizeText(updateRequest.getTitle());
        String content = PostContentSanitizer.sanitize(updateRequest.getContent());
        String contentText = PostContentSanitizer.plainText(content);
        List<String> tags = sensitiveWordManager.desensitizeAll(updateRequest.getTags());

        ThrowUtils.throwIf(contentText.isBlank() && !PostContentSanitizer.hasMedia(content),
                ErrorCode.PARAMS_ERROR, "内容不能为空");
        // 敏感词校验：发布内容命中词库直接拒绝
        ThrowUtils.throwIf(sensitiveWordManager.contains(title) || sensitiveWordManager.contains(contentText),
                ErrorCode.PARAMS_ERROR, "内容包含敏感词，请修改后重试");

        Post post = new Post();
        post.setTitle(title);
        post.setContent(content);
        post.setTags(SearchTypeEnum.toJsonTags(tags));

        if (isAdd) {
            post.setUserId(loginUser.getId());
            ThrowUtils.throwIf(!this.save(post), ErrorCode.SYSTEM_ERROR, "发布失败");
        } else {
            Post oldPost = this.getById(updateRequest.getId());
            ThrowUtils.throwIf(oldPost == null, ErrorCode.NOT_FOUND_ERROR, "帖子不存在");
            // 水平越权防护：仅作者或管理员可编辑
            checkAuthorOrAdmin(oldPost, loginUser);
            post.setId(updateRequest.getId());
            ThrowUtils.throwIf(!this.updateById(post), ErrorCode.OPERATION_ERROR, "更新失败");
        }
        // 双写：事务提交成功后再写 ES，失败不影响主业务（由定时增量兜底）
        registerEsSyncAfterCommit(post.getId(), false);
        return post.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deletePost(long id, LoginUserVO loginUser) {
        Post post = this.getById(id);
        ThrowUtils.throwIf(post == null, ErrorCode.NOT_FOUND_ERROR, "帖子不存在");
        checkAuthorOrAdmin(post, loginUser);
        boolean removed = this.removeById(id);
        // 双写删除态：事务提交后同步 isDelete=1 到 ES，保证检索不再命中
        if (removed) {
            registerEsSyncAfterCommit(id, true);
        }
        return removed;
    }

    @Override
    public IPage<Post> searchFromEs(PostQueryRequest queryRequest) {
        return postEsService.searchFromEs(queryRequest);
    }

    @Override
    public IPage<Post> pagePosts(PostQueryRequest queryRequest, LoginUserVO loginUser) {
        queryRequest.clamp();
        LambdaQueryWrapper<Post> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(queryRequest.getId() != null, Post::getId, queryRequest.getId());
        queryWrapper.eq(queryRequest.getUserId() != null, Post::getUserId, queryRequest.getUserId());
        queryWrapper.like(StringUtils.isNotBlank(queryRequest.getTitle()), Post::getTitle, queryRequest.getTitle());
        queryWrapper.like(StringUtils.isNotBlank(queryRequest.getContent()), Post::getContent, queryRequest.getContent());
        if (CollectionUtils.isNotEmpty(queryRequest.getTags())) {
            for (String tag : queryRequest.getTags()) {
                queryWrapper.like(Post::getTags, "\"" + HtmlUtil.escape(tag) + "\"");
            }
        }
        if (Boolean.TRUE.equals(queryRequest.getMy())) {
            ThrowUtils.throwIf(loginUser == null, ErrorCode.NOT_LOGIN_ERROR);
            queryWrapper.eq(Post::getUserId, loginUser.getId());
        }
        return this.page(new Page<>(queryRequest.getCurrent(), queryRequest.getPageSize()), queryWrapper);
    }

    @Override
    public PostVO getPostVO(Post post) {
        if (post == null) {
            return null;
        }
        PostVO.PostVOBuilder builder = PostVO.builder()
                .id(post.getId())
                .title(post.getTitle())
                .content(post.getContent())
                .tags(SearchTypeEnum.fromJsonTags(post.getTags()))
                .userId(post.getUserId())
                .thumbCount(post.getThumbCount())
                .favourCount(post.getFavourCount())
                .createTime(post.getCreateTime());
        User author = userService.getById(post.getUserId());
        if (author != null) {
            builder.userName(author.getUserName()).userAvatar(author.getUserAvatar());
        }
        return builder.build();
    }

    @Override
    public IPage<PostVO> getPostVOPage(IPage<Post> postPage) {
        List<Post> records = postPage.getRecords();
        IPage<PostVO> voPage = new Page<>(postPage.getCurrent(), postPage.getSize(), postPage.getTotal());
        if (CollectionUtils.isEmpty(records)) {
            return voPage;
        }
        // 批量取作者信息，避免 N+1
        List<Long> userIds = records.stream().map(Post::getUserId).distinct().toList();
        Map<Long, User> userMap = userService.listByIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, user -> user));
        voPage.setRecords(records.stream().map(post -> {
            PostVO.PostVOBuilder builder = PostVO.builder()
                    .id(post.getId())
                    .title(post.getTitle())
                    .content(post.getContent())
                    .tags(SearchTypeEnum.fromJsonTags(post.getTags()))
                    .userId(post.getUserId())
                    .thumbCount(post.getThumbCount())
                    .favourCount(post.getFavourCount())
                    .createTime(post.getCreateTime());
            User author = userMap.get(post.getUserId());
            if (author != null) {
                builder.userName(author.getUserName()).userAvatar(author.getUserAvatar());
            }
            return builder.build();
        }).collect(Collectors.toList()));
        return voPage;
    }

    // ==================== 私有方法 ====================

    /**
     * 双写：注册事务提交后回调。
 * 注意必须注册在事务内（TransactionSynchronizationManager要求），提交后才执行 ES 写入；
 * ES 写入自身捕获异常，仅告警不回滚业务。
     *
     * @param postId    帖子 id
     * @param asDeleted true 时以删除态（isDelete=1）写入 ES
     */
    private void registerEsSyncAfterCommit(long postId, boolean asDeleted) {
        if (!syncProperties.isDualWrite()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                // 提交后重读，保证文档字段（计数、时间）与库内最终值一致
                Post latestPost = PostServiceImpl.this.getById(postId);
                PostEsDTO dto = latestPost != null
                        ? PostEsDTO.objToDto(latestPost)
                        : PostEsDTO.objToDto(buildDeletedStub(postId));
                if (asDeleted && dto != null) {
                    dto.setIsDelete(1);
                }
                postEsService.saveToEs(dto);
            }
        });
    }

    /**
     * 帖子已被物理删除时构造删除态占位文档（保留 id 以完成 ES upsert）
     */
    private Post buildDeletedStub(long postId) {
        Post stub = new Post();
        stub.setId(postId);
        stub.setTitle("");
        stub.setContent("");
        stub.setTags("[]");
        stub.setIsDelete(1);
        return stub;
    }

    /**
     * 内容入库前清洗：HTML 转义 + 脱敏（不拒绝仅打码的场景由调用方决定）
     */
    private String sanitizeText(String text) {
        if (StrUtil.isBlank(text)) {
            return text;
        }
        return HtmlUtil.escape(text.trim());
    }

    private void checkAuthorOrAdmin(Post post, LoginUserVO loginUser) {
        boolean isAdmin = UserRoleEnum.ADMIN.getValue().equals(loginUser.getUserRole());
        ThrowUtils.throwIf(!isAdmin && !Objects.equals(post.getUserId(), loginUser.getId()),
                ErrorCode.NO_AUTH_ERROR);
    }
}
