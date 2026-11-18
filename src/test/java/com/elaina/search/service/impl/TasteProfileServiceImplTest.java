package com.elaina.search.service.impl;
import com.elaina.search.service.impl.personal.TasteProfileServiceImpl;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import com.elaina.search.mapper.ai.ChatSessionMapper;
import com.elaina.search.mapper.personal.TasteProfileMapper;
import com.elaina.search.model.entity.ai.ChatSession;
import com.elaina.search.model.entity.personal.TasteProfile;
import com.elaina.search.model.vo.personal.TasteProfileVO;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 口味画像测试：权重衰减语义（命中 +3、其余 ×0.9）、Top-K、清除、会话解析
 *
 * @author elaina
 */
class TasteProfileServiceImplTest {

    private TasteProfileMapper mapper;

    private ChatSessionMapper chatSessionMapper;

    private TasteProfileServiceImpl service;

    private TasteProfile stored;

    @BeforeEach
    void setUp() {
        mapper = mock(TasteProfileMapper.class);
        chatSessionMapper = mock(ChatSessionMapper.class);
        service = new TasteProfileServiceImpl(mapper, chatSessionMapper);
        stored = null;
    }

    private void givenExistingProfile() {
        stored = new TasteProfile();
        stored.setId(1L);
        stored.setUserId(9L);
        stored.setTagsJson("[]");
        stored.setKeywordsJson("[]");
        when(mapper.selectOne(any())).thenReturn(stored);
        when(mapper.updateById(any(TasteProfile.class))).thenReturn(1);
    }

    @Test
    @DisplayName("首次记录：建行并写入权重 3")
    void should_record_first_keyword() {
        givenExistingProfile();
        service.recordSearchKeyword(9L, "elaina");

        ArgumentCaptor<TasteProfile> captor = ArgumentCaptor.forClass(TasteProfile.class);
        org.mockito.Mockito.verify(mapper).updateById(captor.capture());
        TasteProfileVO profile = service.getMyProfile(9L);
        assertEquals(1, profile.getKeywords().size());
        assertEquals("elaina", profile.getKeywords().get(0).getKeyword());
        assertEquals(3, profile.getKeywords().get(0).getWeight());
        assertTrue(profile.getTags().isEmpty());
    }

    @Test
    @DisplayName("衰减语义：第二次记录其他词，旧词 ×0.9")
    void should_decay_other_entries() {
        givenExistingProfile();
        service.recordSearchKeyword(9L, "a");
        service.recordSearchKeyword(9L, "b");

        TasteProfileVO profile = service.getMyProfile(9L);
        assertEquals(2, profile.getKeywords().size());
        // a: 3*0.9=2（int 取整），b: 3
        TasteProfileVO.KeywordWeight a = profile.getKeywords().stream()
                .filter(k -> k.getKeyword().equals("a")).findFirst().orElseThrow();
        TasteProfileVO.KeywordWeight b = profile.getKeywords().stream()
                .filter(k -> k.getKeyword().equals("b")).findFirst().orElseThrow();
        assertEquals(2, a.getWeight());
        assertEquals(3, b.getWeight());
    }

    @Test
    @DisplayName("收藏标签记录进 tags 列；空白/超长条目被忽略")
    void should_record_tags_and_skip_invalid() {
        givenExistingProfile();
        service.recordFavoriteTags(9L, List.of("elaina", "  ", "x".repeat(31)));

        TasteProfileVO profile = service.getMyProfile(9L);
        assertEquals(1, profile.getTags().size());
        assertEquals("elaina", profile.getTags().get(0).getTag());
    }

    @Test
    @DisplayName("信号治理：来源名等噪声词（bing/baidu/类型名）不入库")
    void should_reject_noise_words() {
        givenExistingProfile();
        service.recordFavoriteTags(9L, List.of("bing", "Baidu", "picture"));
        service.recordSearchKeyword(9L, "elaina");

        TasteProfileVO profile = service.getMyProfile(9L);
        assertTrue(profile.getTags().isEmpty());
        // 真实偏好正常沉淀
        assertEquals(1, profile.getKeywords().size());
        assertEquals("elaina", profile.getKeywords().get(0).getKeyword());
    }

    @Test
    @DisplayName("清除画像：删除行；后续查询返回空结构")
    void should_clear_profile() {
        givenExistingProfile();
        when(mapper.delete(any())).thenReturn(1);
        assertTrue(service.clearMyProfile(9L));
        when(mapper.selectOne(any())).thenReturn(null);
        TasteProfileVO profile = service.getMyProfile(9L);
        assertTrue(profile.getTags().isEmpty());
        assertTrue(profile.getKeywords().isEmpty());
    }

    @Test
    @DisplayName("会话解析：命中返回 userId，未命中返回 null")
    void should_resolve_user_from_session() {
        ChatSession session = new ChatSession();
        session.setSessionKey("s-1");
        session.setUserId(42L);
        when(chatSessionMapper.selectOne(any())).thenReturn(session);
        assertEquals(42L, service.resolveUserIdFromSession("s-1"));
        when(chatSessionMapper.selectOne(any())).thenReturn(null);
        assertEquals(null, service.resolveUserIdFromSession("ghost"));
    }
}
