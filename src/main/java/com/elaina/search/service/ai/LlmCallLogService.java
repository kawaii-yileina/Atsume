package com.elaina.search.service.ai;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.dto.ai.LlmCallLogQuery;
import com.elaina.search.model.entity.ai.LlmCallLog;
import com.elaina.search.model.vo.ai.LlmCallLogDetailVO;
import com.elaina.search.model.vo.ai.LlmCallLogVO;

/**
 * 模型调用审计服务：写入调用记录、按条件查询、按保留期清理。
 *
 * @author elaina
 */
public interface LlmCallLogService {

    /**
     * 写入一条调用记录；调用方负责保证必填字段完整。
     */
    void save(LlmCallLog log);

    /**
     * 分页查询调用列表，不返回请求与响应正文。
     */
    IPage<LlmCallLogVO> page(LlmCallLogQuery query);

    /**
     * 查询单条调用的完整请求与响应；不存在时抛出业务异常。
     */
    LlmCallLogDetailVO detail(long id);

    /**
     * 删除早于指定时间的记录，返回删除条数。
     */
    int deleteBefore(LocalDateTime cutoff);
}
