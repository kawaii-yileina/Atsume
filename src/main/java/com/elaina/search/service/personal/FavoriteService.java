package com.elaina.search.service.personal;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;
import com.elaina.search.model.dto.favorite.FavoriteAddRequest;
import com.elaina.search.model.dto.favorite.FavoriteExistsRequest;
import com.elaina.search.model.dto.favorite.FavoriteStatusRequest;
import com.elaina.search.model.entity.personal.FavoriteItem;
import com.elaina.search.model.vo.personal.FavoriteItemVO;
import com.elaina.search.model.vo.search.SearchVO;

/**
 * 跨源收藏服务（创新特性①：跨源统一收藏 + 标签归一）。
 *
 * 桌面版单用户，所有方法都不再接收用户 ID。
 *
 * @author elaina
 */
public interface FavoriteService extends IService<FavoriteItem> {

    /**
     * 收藏（幂等：同类型同内容唯一），返回收藏记录 id。
     */
    long addFavorite(FavoriteAddRequest addRequest);

    /**
     * 按指定状态收藏：未收藏则新建，已收藏则更新状态与来源信息。
     *
     * 详情页的点选菜单直接调这里，避免“先取消再收藏”造成记录 id 变化。
     */
    long collectFavorite(FavoriteAddRequest addRequest, String status);

    /**
     * 修改收藏状态（按类型 + 内容键定位）。
     */
    boolean updateStatus(FavoriteStatusRequest request);

    /**
     * 按类型 + 内容键取消收藏；前端不一定持有收藏记录 id。
     */
    boolean removeFavoriteByKey(String contentType, String contentKey);

    /**
     * 查询单条收藏（菜单回显当前状态；未收藏返回 null）。
     */
    FavoriteItemVO findFavorite(String contentType, String contentKey);

    /**
     * 取消收藏（幂等）。
     */
    boolean removeFavorite(long id);

    /**
     * 收藏分页（可按内容类型与收藏状态过滤）。
     */
    IPage<FavoriteItem> listMyFavorites(String contentType, String status, long current, long pageSize);

    /**
     * 收藏分页（在状态基础上再按「我的」页内容分类过滤）。
     *
     * {@code category} 为空表示全部类型；分类值不合法会抛参数错误。
     */
    IPage<FavoriteItem> listMyFavorites(String contentType, String status, String category,
                                        long current, long pageSize);

    /**
     * 收藏记录转视图：标签 JSON 字符串解析为数组。
     */
    FavoriteItemVO toVo(FavoriteItem item);

    /**
     * 是否已收藏（各结果卡片加载时回显收藏状态用）。
     */
    boolean isFavorited(String contentType, String contentKey);

    /**
     * 收藏开关：已收藏则取消并返回 false，未收藏则收藏并返回 true（幂等按钮语义）。
     */
    boolean toggleFavorite(FavoriteAddRequest addRequest);

    /**
     * 回填搜索结果的收藏状态：从 VO 的各结果列表提取内容键，
     * 一次 SQL 查出已收藏的键写入 vo.favoritedKeys。
     */
    void fillFavoritedKeys(SearchVO vo);

    /**
     * 批量查询哪些键已收藏，返回命中的"类型:键"复合键列表（一次 SQL）。
     */
    List<String> listExistingKeys(List<FavoriteExistsRequest.Item> items);
}
