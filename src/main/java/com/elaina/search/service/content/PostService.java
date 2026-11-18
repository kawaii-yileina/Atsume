package com.elaina.search.service.content;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;
import com.elaina.search.model.dto.post.PostQueryRequest;
import com.elaina.search.model.dto.post.PostUpdateRequest;
import com.elaina.search.model.entity.content.Post;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.model.vo.content.PostVO;

/**
 * 帖子服务
 *
 * @author elaina
 */
public interface PostService extends IService<Post> {

    /**
     * 新增/更新帖子（id 为空即新增），返回帖子 id
     */
    long doPostUpdate(PostUpdateRequest updateRequest, LoginUserVO loginUser);

    /**
     * 删除帖子（水平越权防护：仅作者或管理员）
     */
    boolean deletePost(long id, LoginUserVO loginUser);

    /**
     * 条件分页查询（MySQL，管理端/个人中心使用）
     */
    IPage<Post> pagePosts(PostQueryRequest queryRequest, LoginUserVO loginUser);

    /**
     * ES 全文检索帖子（标题/正文分词匹配，走相关性得分排序）
     */
    IPage<Post> searchFromEs(PostQueryRequest queryRequest);

    PostVO getPostVO(Post post);

    IPage<PostVO> getPostVOPage(IPage<Post> postPage);
}
