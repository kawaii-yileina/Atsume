package com.elaina.search.service.personal;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.dto.personal.WatchProgressSaveRequest;
import com.elaina.search.model.vo.work.WatchProgressVO;

/**
 * 连续内容观看进度：记住每部作品看到哪一集/章、播放到第几秒
 *
 * @author elaina
 */
public interface WatchProgressService {

    /**
     * 保存/覆盖进度（同用户同作品仅一行）
     */
    void save(long userId, WatchProgressSaveRequest request);

    /**
     * 查询某部作品的进度（不存在返回 null）
     */
    WatchProgressVO get(long userId, String contentType, String contentKey);

    /**
     * 我的观看历史（按最近观看倒序）
     */
    IPage<WatchProgressVO> page(long userId, long current, long pageSize);

    /**
     * 删除一条历史（仅本人）
     */
    boolean delete(long id, long userId);
}
