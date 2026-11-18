package com.elaina.search.service.impl.personal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.mapper.ai.ChatSessionMapper;
import com.elaina.search.mapper.personal.TasteProfileMapper;
import com.elaina.search.model.entity.ai.ChatSession;
import com.elaina.search.model.entity.personal.TasteProfile;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.vo.personal.TasteProfileVO;
import com.elaina.search.service.personal.TasteProfileService;
import com.elaina.search.utils.text.JsonUtils;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * 口味画像实现
 * 权重算法：每次写入时全表条目权重 ×0.9（int 向下取整，天然遗忘冷偏好），
 * 命中条目 +3；每类条目最多保留 30 个（超出淘汰权重最低者）。
 * 可靠性约束：画像记录属旁路增强，任何失败只记日志，绝不抛出影响搜索/收藏主流程。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class TasteProfileServiceImpl implements TasteProfileService {

    /**
     * 单次命中的权重增量
     */
    private static final int HIT_INCREMENT = 3;

    /**
     * 单次负反馈的权重减量
     */
    private static final int DISLIKE_DECREMENT = -5;

    /**
     * 权重上限
     */
    private static final int WEIGHT_CAP = 999;

    /**
     * 每类条目保留上限
     */
    private static final int MAX_ENTRIES = 30;

    /**
     * 衰减比例（×0.9，int 运算）
     */
    private static final int DECAY_NUMERATOR = 9;

    private static final int DECAY_DENOMINATOR = 10;

    /**
     * 信号黑名单（信号治理）：来源名/UI 词/类型名不是用户口味，绝不入库；
     * 新增数据源时同步维护本清单
     */
    private static final Set<String> NOISE_WORDS = Set.of(
            "bing", "baidu", "sogou", "nexus", "nexussearch",
            SearchTypeEnum.PICTURE.getValue(), SearchTypeEnum.WEB.getValue(),
            SearchTypeEnum.POST.getValue(), SearchTypeEnum.USER.getValue(),
            SearchTypeEnum.ALBUM.getValue(), SearchTypeEnum.ILLUSTRATION.getValue(),
            SearchTypeEnum.VIDEO.getValue(),
            "image", "photo", "yandere", "pixiv", "danbooru");

    private final TasteProfileMapper tasteProfileMapper;

    private final ChatSessionMapper chatSessionMapper;

    @Override
    public void recordSearchKeyword(Long userId, String keyword) {
        recordQuietly(userId, keyword, TasteProfile::getKeywordsJson,
                (profile, json) -> profile.setKeywordsJson(json),
                TasteProfile::getKeywordsJson, HIT_INCREMENT);
    }

    @Override
    public void recordFavoriteTags(Long userId, List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return;
        }
        for (String tag : tags) {
            recordQuietly(userId, tag, TasteProfile::getTagsJson,
                    (profile, json) -> profile.setTagsJson(json),
                    TasteProfile::getTagsJson, HIT_INCREMENT);
        }
    }

    @Override
    public void recordDislikeKeywords(Long userId, List<String> keywords) {
        if (keywords == null || keywords.isEmpty()) {
            return;
        }
        for (String keyword : keywords) {
            // 负反馈强度大于正反馈：一次 dislike 抵消约一次正命中并额外衰减
            recordQuietly(userId, keyword, TasteProfile::getKeywordsJson,
                    (profile, json) -> profile.setKeywordsJson(json),
                    TasteProfile::getKeywordsJson, DISLIKE_DECREMENT);
        }
    }

    /**
     * 通用记录：读取现有 JSON → 全量衰减 → 命中按 delta 增减（权重 ≤0 移除）→ 裁剪 Top-K → 落库；
     * 任何异常静默（画像不能拖垮主流程）
     */
    private void recordQuietly(Long userId, String entry, Function<TasteProfile, String> getter,
                               BiConsumer<TasteProfile, String> setter,
                               Function<TasteProfile, String> getterForRead, int delta) {
        if (userId == null || StringUtils.isBlank(entry)) {
            return;
        }
        String normalized = StringUtils.normalizeSpace(entry.trim());
        if (normalized.isEmpty() || normalized.length() > 30) {
            return;
        }
        // 信号治理：来源名/UI 词不是用户口味（黑名单统一拦截，含大小写变体）
        if (NOISE_WORDS.contains(normalized.toLowerCase())) {
            return;
        }
        try {
            TasteProfile profile = getOrCreate(userId);
            List<TasteProfileVO.KeywordWeight> entries = deserializeKeywords(getterForRead.apply(profile));
            // 全量衰减
            for (TasteProfileVO.KeywordWeight existing : entries) {
                existing.setWeight(existing.getWeight() * DECAY_NUMERATOR / DECAY_DENOMINATOR);
            }
            // 命中按 delta 增减（负反馈可归零移除）
            TasteProfileVO.KeywordWeight hit = entries.stream()
                    .filter(e -> e.getKeyword().equals(normalized))
                    .findFirst()
                    .orElseGet(() -> {
                        TasteProfileVO.KeywordWeight created = TasteProfileVO.KeywordWeight.builder()
                                .keyword(normalized).weight(0).build();
                        entries.add(created);
                        return created;
                    });
            int updated = hit.getWeight() + delta;
            if (updated <= 0) {
                // 权重归零：负反馈后直接遗忘该词
                entries.remove(hit);
            } else {
                hit.setWeight(Math.min(updated, WEIGHT_CAP));
            }
            // 裁剪 Top-K（保留权重最高者）
            entries.sort(Comparator.comparingInt(TasteProfileVO.KeywordWeight::getWeight).reversed());
            if (entries.size() > MAX_ENTRIES) {
                entries.subList(MAX_ENTRIES, entries.size()).clear();
            }
            setter.accept(profile, serializeKeywords(entries));
            tasteProfileMapper.updateById(profile);
        } catch (Exception e) {
            log.warn("taste profile record failed, userId={}, entry length={}, reason={}",
                    userId, normalized.length(), e.getMessage());
        }
    }

    @Override
    public TasteProfileVO getMyProfile(long userId) {
        TasteProfile profile = tasteProfileMapper.selectOne(new LambdaQueryWrapper<TasteProfile>()
                .eq(TasteProfile::getUserId, userId));
        List<TasteProfileVO.KeywordWeight> tags = deserializeKeywords(profile == null ? null : profile.getTagsJson());
        List<TasteProfileVO.KeywordWeight> keywords =
                deserializeKeywords(profile == null ? null : profile.getKeywordsJson());
        tags.sort(Comparator.comparingInt(TasteProfileVO.KeywordWeight::getWeight).reversed());
        keywords.sort(Comparator.comparingInt(TasteProfileVO.KeywordWeight::getWeight).reversed());
        List<TasteProfileVO.TagWeight> tagWeights = tags.stream()
                .map(e -> TasteProfileVO.TagWeight.builder().tag(e.getKeyword()).weight(e.getWeight()).build())
                .toList();
        return TasteProfileVO.builder().tags(tagWeights).keywords(keywords).build();
    }

    @Override
    public boolean clearMyProfile(long userId) {
        return tasteProfileMapper.delete(new LambdaQueryWrapper<TasteProfile>()
                .eq(TasteProfile::getUserId, userId)) >= 0;
    }

    @Override
    public Long resolveUserIdFromSession(String sessionKey) {
        if (StringUtils.isBlank(sessionKey)) {
            return null;
        }
        ChatSession session = chatSessionMapper.selectOne(new LambdaQueryWrapper<ChatSession>()
                .eq(ChatSession::getSessionKey, sessionKey)
                .last("limit 1"));
        return session == null ? null : session.getUserId();
    }

    /**
     * 取画像行；不存在则建空行（upsert 语义；并发撞 uk 由调用方 catch 静默）
     */
    private TasteProfile getOrCreate(long userId) {
        TasteProfile profile = tasteProfileMapper.selectOne(new LambdaQueryWrapper<TasteProfile>()
                .eq(TasteProfile::getUserId, userId));
        if (profile != null) {
            return profile;
        }
        TasteProfile created = new TasteProfile();
        created.setUserId(userId);
        created.setTagsJson("[]");
        created.setKeywordsJson("[]");
        try {
            tasteProfileMapper.insert(created);
            return created;
        } catch (DuplicateKeyException e) {
            // 并发首次写入：读已有行
            TasteProfile existing = tasteProfileMapper.selectOne(new LambdaQueryWrapper<TasteProfile>()
                    .eq(TasteProfile::getUserId, userId));
            if (existing == null) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR, "画像行创建失败");
            }
            return existing;
        }
    }

    private List<TasteProfileVO.KeywordWeight> deserializeKeywords(String json) {
        if (StringUtils.isBlank(json)) {
            return new ArrayList<>();
        }
        try {
            return JsonUtils.toList(json, TasteProfileVO.KeywordWeight.class);
        } catch (RuntimeException e) {
            // 历史数据损坏：从空开始，不让画像层报错
            return new ArrayList<>();
        }
    }

    private String serializeKeywords(List<TasteProfileVO.KeywordWeight> entries) {
        return JsonUtils.toJson(entries);
    }
}
