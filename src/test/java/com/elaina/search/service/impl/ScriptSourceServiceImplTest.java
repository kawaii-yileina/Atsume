package com.elaina.search.service.impl;
import com.elaina.search.service.impl.script.ScriptSourceServiceImpl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.mockito.ArgumentCaptor;

import java.util.List;

import com.elaina.search.exception.BusinessException;
import com.elaina.search.mapper.script.ScriptSourceMapper;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.enums.ScriptSourceStatusEnum;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.script.analyze.ScriptStaticAnalyzer;
import com.elaina.search.script.analyze.StaticAnalysisResult;
import com.elaina.search.script.model.ScriptMetaParser;
import com.elaina.search.service.script.ScriptDevTaskService;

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

    private ScriptStaticAnalyzer staticAnalyzer;

    private ScriptSourceServiceImpl service;

    @BeforeEach
    void setUp() {
        scriptSourceMapper = mock(ScriptSourceMapper.class);
        devTaskService = mock(ScriptDevTaskService.class);
        staticAnalyzer = mock(ScriptStaticAnalyzer.class);
        when(staticAnalyzer.analyze(any())).thenReturn(StaticAnalysisResult.pass());
        service = new ScriptSourceServiceImpl(scriptSourceMapper, devTaskService, staticAnalyzer);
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

    @Test
    @DisplayName("可见性：非本人修改被拒绝")
    void should_reject_visibility_change_by_non_owner() {
        when(scriptSourceMapper.selectById(1L)).thenReturn(existing(2L, "PRIVATE"));
        assertThrows(BusinessException.class,
                () -> service.updateVisibility(1L, 9L, false, "PUBLIC"));
        verify(scriptSourceMapper, never()).updateById(any(ScriptSource.class));
    }

    @Test
    @DisplayName("可见性：本人可把私有源改为公开")
    void should_allow_owner_to_publish_source() {
        when(scriptSourceMapper.selectById(1L)).thenReturn(existing(9L, "PRIVATE"));
        when(scriptSourceMapper.updateById(any(ScriptSource.class))).thenReturn(1);
        assertTrue(service.updateVisibility(1L, 9L, false, "PUBLIC"));
    }

    @Test
    @DisplayName("编辑脚本：脚本名与注册表键不一致时拒绝")
    void should_reject_content_rename() {
        when(scriptSourceMapper.selectById(1L)).thenReturn(existing(9L, "PRIVATE"));
        String renamed = SCRIPT_CONTENT.replace("\"name\":\"foo\"", "\"name\":\"bar\"");
        assertThrows(BusinessException.class,
                () -> service.updateContent(1L, 9L, false, renamed));
    }

    @Test
    @DisplayName("编辑脚本：静态扫描不通过时拒绝")
    void should_reject_content_when_static_analysis_fails() {
        when(scriptSourceMapper.selectById(1L)).thenReturn(existing(9L, "PRIVATE"));
        when(staticAnalyzer.analyze(any())).thenReturn(StaticAnalysisResult.fail(List.of("forbidden")));
        assertThrows(BusinessException.class,
                () -> service.updateContent(1L, 9L, false, SCRIPT_CONTENT));
    }

    @Test
    @DisplayName("图片代理开关：写入脚本元数据")
    void should_write_image_proxy_flag_into_meta() {
        ScriptSource source = existing(9L, "PRIVATE");
        source.setContent(SCRIPT_CONTENT);
        when(scriptSourceMapper.selectById(1L)).thenReturn(source);
        when(scriptSourceMapper.updateById(any(ScriptSource.class))).thenReturn(1);
        assertTrue(service.updateImageProxyFlag(1L, 9L, false, true));
        assertEquals(Boolean.TRUE, ScriptMetaParser.parse(source.getContent()).getImageProxy());
    }

    @Test
    @DisplayName("所有者可停用自己的源，状态写入 DISABLED")
    void should_allow_owner_to_disable_source() {
        when(scriptSourceMapper.selectById(1L)).thenReturn(existing(9L, "PRIVATE"));
        when(scriptSourceMapper.updateById(any(ScriptSource.class))).thenReturn(1);
        ArgumentCaptor<ScriptSource> captor = ArgumentCaptor.forClass(ScriptSource.class);

        assertTrue(service.updateStatus(1L, 9L, false, ScriptSourceStatusEnum.DISABLED));

        verify(scriptSourceMapper).updateById(captor.capture());
        assertEquals("DISABLED", captor.getValue().getStatus());
    }

    @Test
    @DisplayName("非所有者不能停用或删除别人的源")
    void should_reject_status_and_delete_for_non_owner() {
        when(scriptSourceMapper.selectById(1L)).thenReturn(existing(2L, "PRIVATE"));

        assertThrows(BusinessException.class,
                () -> service.updateStatus(1L, 9L, false, ScriptSourceStatusEnum.DISABLED));
        assertThrows(BusinessException.class, () -> service.delete(1L, 9L, false));
        verify(scriptSourceMapper, never()).deleteById(1L);
    }

    @Test
    @DisplayName("所有者可删除自己的源")
    void should_allow_owner_to_delete_source() {
        when(scriptSourceMapper.selectById(1L)).thenReturn(existing(9L, "PRIVATE"));
        when(scriptSourceMapper.deleteById(1L)).thenReturn(1);

        assertTrue(service.delete(1L, 9L, false));

        verify(scriptSourceMapper).deleteById(1L);
    }
}
