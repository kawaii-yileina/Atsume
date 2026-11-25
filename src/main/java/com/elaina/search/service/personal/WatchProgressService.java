package com.elaina.search.service.personal;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.dto.personal.WatchProgressSaveRequest;
import com.elaina.search.model.vo.work.WatchProgressVO;

/**
 * 观看进度服务：桌面版单用户，按 (类型, 作品) 幂等覆盖。
 *
 * @author elaina
 */
public interface WatchProgressService {

    /**
     * 保存或更新进度。
     */
    void save(WatchProgressSaveRequest request);

    /**
     * 查询单条进度。
     */
    WatchProgressVO get(String contentType, String contentKey);

    /**
     * 全部进度分页。
     */
    IPage<WatchProgressVO> page(long current, long pageSize);

    /**
     * 按内容分类过滤的进度分页。
     */
    IPage<WatchProgressVO> page(String category, long current, long pageSize);

    /**
     * 删除一条进度。
     */
    boolean delete(long id);
}
