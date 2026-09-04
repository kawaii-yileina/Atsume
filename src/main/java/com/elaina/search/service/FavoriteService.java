package com.elaina.search.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;
import com.elaina.search.model.dto.favorite.FavoriteAddRequest;
import com.elaina.search.model.entity.FavoriteItem;

/**
 * 跨源收藏服务（创新特性①：跨源统一收藏 + 标签归一）
 *
 * @author elaina
 */
public interface FavoriteService extends IService<FavoriteItem> {

    /**
     * 收藏（幂等：同用户同类型同内容唯一），返回收藏记录 id
     */
    long addFavorite(FavoriteAddRequest addRequest, long userId);

    /**
     * 取消收藏（幂等）
     */
    boolean removeFavorite(long id, long userId);

    /**
     * 我的收藏分页（可按内容类型过滤）
     */
    IPage<FavoriteItem> listMyFavorites(long userId, String contentType, long current, long pageSize);
}
