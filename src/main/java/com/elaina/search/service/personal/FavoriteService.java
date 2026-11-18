package com.elaina.search.service.personal;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;
import com.elaina.search.model.dto.favorite.FavoriteAddRequest;
import com.elaina.search.model.dto.favorite.FavoriteExistsRequest;
import com.elaina.search.model.entity.personal.FavoriteItem;
import com.elaina.search.model.vo.personal.FavoriteItemVO;
import com.elaina.search.model.vo.search.SearchVO;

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

    /**
     * 收藏记录转视图：标签 JSON 字符串解析为数组
     */
    FavoriteItemVO toVo(FavoriteItem item);

    /**
     * 是否已收藏（各结果卡片加载时回显收藏状态用）
     */
    boolean isFavorited(long userId, String contentType, String contentKey);

    /**
     * 收藏开关：已收藏则取消并返回 false，未收藏则收藏并返回 true（幂等按钮语义）
     */
    boolean toggleFavorite(FavoriteAddRequest addRequest, long userId);

    /**
     * 回填搜索结果的收藏状态：从 VO 的各结果列表提取内容键，
     * 一次 SQL 查出已收藏的键写入 vo.favoritedKeys（未登录不回填）
     */
    void fillFavoritedKeys(SearchVO vo, Long userId);

    /**
     * 批量查询哪些键已收藏，返回命中的"类型:键"复合键列表（一次 SQL）
     */
    List<String> listExistingKeys(long userId, List<FavoriteExistsRequest.Item> items);
}
