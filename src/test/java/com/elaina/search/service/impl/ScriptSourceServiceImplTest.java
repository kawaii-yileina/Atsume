package com.elaina.search.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.elaina.search.exception.BusinessException;
import com.elaina.search.mapper.ScriptSourceMapper;
import com.elaina.search.model.entity.ScriptDevTask;
import com.elaina.search.model.entity.ScriptRevision;
import com.elaina.search.model.entity.ScriptSource;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.service.ScriptDevTaskService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 生效脚本源安全测试（A4.1）：名称冲突时禁止跨用户/内置源覆盖，管理员放行可提升为公开，
 * 并把任务目标地址持久化到 source_url 供 FIX 流程定位。
 *
 * @author elaina
 */
class ScriptSourceServiceImplTest {

    private static final String SCRIPT_CONTENT = """
            /* nexus-script
            {"name":"foo","searchType":"illustration","displayName":"示例","requiresAuth":false,
             "allowedHosts":["example.com"]}
            */
            function search(keyword, page, opts) {
              return { items: [] };
            }
            """;

    private ScriptSourceMapper scriptSourceMapper;

    private ScriptDevTaskService devTaskService;

    private ScriptSourceServiceImpl service;

    @BeforeEach
    void setUp() {
        scriptSourceMapper = mock(ScriptSourceMapper.class);
        devTaskService = mock(ScriptDevTaskService.class);
        service = new ScriptSourceServiceImpl(scriptSourceMapper, devTaskService);
    }

    private ScriptRevision revision(long ownerId) {
        ScriptRevision revision = new ScriptRevision();
        revision.setId(100L);
        revision.setScriptName("foo");
        revision.setOwnerUserId(ownerId);
        revision.setContent(SCRIPT_CONTENT);
        return revision;
    }

    private ScriptSource existing(Long ownerId, String visibility) {
        ScriptSource source = new ScriptSource();
        source.setId(1L);
        source.setScriptName("foo");
        source.setOwnerUserId(ownerId);
        source.setVisibility(visibility);
        return source;
    }

    @Test
    @DisplayName("覆盖他人脚本源：拒绝且不落库")
    void should_reject_overwrite_of_other_users_source() {
        when(scriptSourceMapper.selectOne(any())).thenReturn(existing(2L, "PRIVATE"));
        assertThrows(BusinessException.class,
                () -> service.applyRevision(revision(9L), ScriptVisibilityEnum.PRIVATE));
        verify(scriptSourceMapper, never()).updateById(any(ScriptSource.class));
    }

    @Test
    @DisplayName("覆盖内置源（owner=null）：拒绝")
    void should_reject_overwrite_of_builtin_source() {
        when(scriptSourceMapper.selectOne(any())).thenReturn(existing(null, "PUBLIC"));
        assertThrows(BusinessException.class,
                () -> service.applyRevision(revision(9L), ScriptVisibilityEnum.PRIVATE));
        verify(scriptSourceMapper, never()).updateById(any(ScriptSource.class));
    }

    @Test
    @DisplayName("管理员放行本人私有源：提升为 PUBLIC")
    void should_publish_own_private_source_on_admin_approve() {
        ScriptSource own = existing(9L, "PRIVATE");
        when(scriptSourceMapper.selectOne(any())).thenReturn(own);
        service.applyRevision(revision(9L), ScriptVisibilityEnum.PUBLIC);
        assertEquals("PUBLIC", own.getVisibility());
        verify(scriptSourceMapper).updateById(any(ScriptSource.class));
    }

    @Test
    @DisplayName("用户 apply 自己的公开源：不回退可见性")
    void should_not_downgrade_public_source_on_user_apply() {
        ScriptSource own = existing(9L, "PUBLIC");
        when(scriptSourceMapper.selectOne(any())).thenReturn(own);
        service.applyRevision(revision(9L), ScriptVisibilityEnum.PRIVATE);
        assertEquals("PUBLIC", own.getVisibility());
        verify(scriptSourceMapper).updateById(any(ScriptSource.class));
    }

    @Test
    @DisplayName("新建源：从任务目标地址持久化 source_url")
    void should_persist_source_url_from_task() {
        ScriptRevision revision = revision(9L);
        revision.setTaskId(7L);
        ScriptDevTask task = new ScriptDevTask();
        task.setId(7L);
        task.setTargetUrl("https://example.com");
        when(devTaskService.getById(7L)).thenReturn(task);

        ScriptSource result = service.applyRevision(revision, ScriptVisibilityEnum.PRIVATE);

        assertEquals("https://example.com", result.getSourceUrl());
    }
}
