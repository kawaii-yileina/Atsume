package com.elaina.search.model.entity.discover;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 发现页缓存行。
 *
 * 一个来源一行（例如番剧放送表），payload 存的是不含用户信息的原始结果，
 * 用户自己的观看记录和收藏状态每次请求时再叠加，避免把个人数据写进公共缓存。
 *
 * @author elaina
 */
@TableName(value = "discover_cache")
@Data
public class DiscoverCache implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId
    private String cacheKey;

    private String payloadJson;

    private LocalDateTime fetchedAt;

    private LocalDateTime expiresAt;

    /**
     * 最近一次刷新失败的原因；成功后置空。
     */
    private String lastError;
}
