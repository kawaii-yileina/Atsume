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
import com.elaina.search.model.entity.script.ScriptSourceHistory;
import com.elaina.search.model.enums.ScriptSourceStatusEnum;
import com.elaina.search.script.analyze.ScriptStaticAnalyzer;
import com.elaina.search.script.analyze.StaticAnalysisResult;
import com.elaina.search.script.model.ScriptMetaParser;
import com.elaina.search.service.script.ScriptDevTaskService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 生效脚本源测试：启用、内容校验、图片代理开关和状态维护。
 *
 * @author elaina
 */
class ScriptSourceServiceImplTest {

    private static final String SCRIPT_CONTENT = """
            /* atsume-script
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

    private com.elaina.search.mapper.script.ScriptSourceHistoryMapper historyMapper;

    private com.elaina.search.quality.health.SourceHealthTracker healthTracker;

    private ScriptSourceServiceImpl service;

    @BeforeEach
    void setUp() {
        scriptSourceMapper = mock(ScriptSourceMapper.class);
        devTaskService = mock(ScriptDevTaskService.class);
        staticAnalyzer = mock(ScriptStaticAnalyzer.class);
        historyMapper = mock(com.elaina.search.mapper.script.ScriptSourceHistoryMapper.class);
        healthTracker = mock(com.elaina.search.quality.health.SourceHealthTracker.class);
        when(staticAnalyzer.analyze(any())).thenReturn(StaticAnalysisResult.pass());
        service = new ScriptSourceServiceImpl(scriptSourceMapper, historyMapper,
                devTaskService, staticAnalyzer, healthTracker);
    }

    private ScriptRevision revision() {
        ScriptRevision revision = new ScriptRevision();
        revision.setId(100L);
        revision.setScriptName("foo");
        revision.setContent(SCRIPT_CONTENT);
        return revision;
    }

    private ScriptSource existing() {
        ScriptSource source = new ScriptSource();
        source.setId(1L);
        source.setScriptName("foo");
        return source;
    }

    @Test
    @DisplayName("启用脚本源：写入脚本内容")
    void should_apply_source() {
        ScriptSource own = existing();
        when(scriptSourceMapper.selectOne(any())).thenReturn(own);
        service.applyRevision(revision());
        verify(scriptSourceMapper).updateById(any(ScriptSource.class));
        assertEquals(SCRIPT_CONTENT, own.getContent());
    }

    @Test
    @DisplayName("新建源：从任务目标地址持久化 source_url")
    void should_persist_source_url_from_task() {
        ScriptRevision revision = revision();
        revision.setTaskId(7L);
        ScriptDevTask task = new ScriptDevTask();
        task.setId(7L);
        task.setTargetUrl("https://example.com");
        when(devTaskService.getById(7L)).thenReturn(task);

        ScriptSource result = service.applyRevision(revision);

        assertEquals("https://example.com", result.getSourceUrl());
    }

    @Test
    @DisplayName("编辑脚本：脚本名与注册表键不一致时拒绝")
    void should_reject_content_rename() {
        when(scriptSourceMapper.selectById(1L)).thenReturn(existing());
        String renamed = SCRIPT_CONTENT.replace("\"name\":\"foo\"", "\"name\":\"bar\"");
        assertThrows(BusinessException.class,
                () -> service.updateContent(1L, renamed));
    }

    @Test
    @DisplayName("编辑脚本：静态扫描不通过时拒绝")
    void should_reject_content_when_static_analysis_fails() {
        when(scriptSourceMapper.selectById(1L)).thenReturn(existing());
        when(staticAnalyzer.analyze(any())).thenReturn(StaticAnalysisResult.fail(List.of("forbidden")));
        assertThrows(BusinessException.class,
                () -> service.updateContent(1L, SCRIPT_CONTENT));
    }

    @Test
    @DisplayName("图片代理开关：写入脚本元数据")
    void should_write_image_proxy_flag_into_meta() {
        ScriptSource source = existing();
        source.setContent(SCRIPT_CONTENT);
        when(scriptSourceMapper.selectById(1L)).thenReturn(source);
        when(scriptSourceMapper.updateById(any(ScriptSource.class))).thenReturn(1);
        assertTrue(service.updateImageProxyFlag(1L, true));
        assertEquals(Boolean.TRUE, ScriptMetaParser.parse(source.getContent()).getImageProxy());
    }

    @Test
    @DisplayName("导入脚本：新脚本写成启用状态")
    void should_import_new_script_as_active_source() {
        when(scriptSourceMapper.selectOne(any())).thenReturn(null);
        when(scriptSourceMapper.insert(any(ScriptSource.class))).thenReturn(1);

        ScriptSource imported = service.importScript(SCRIPT_CONTENT, false);

        assertEquals("foo", imported.getScriptName());
        assertEquals("illustration", imported.getSearchType());
        assertEquals(ScriptSourceStatusEnum.ACTIVE.getValue(), imported.getStatus());
        assertEquals(SCRIPT_CONTENT, imported.getContent());
        verify(scriptSourceMapper).insert(any(ScriptSource.class));
        verify(healthTracker).reset("foo");
    }

    @Test
    @DisplayName("导入脚本：同名未确认覆盖时拒绝")
    void should_reject_import_when_name_exists_without_overwrite() {
        when(scriptSourceMapper.selectOne(any())).thenReturn(existing());

        assertThrows(BusinessException.class, () -> service.importScript(SCRIPT_CONTENT, false));

        verify(scriptSourceMapper, never()).insert(any(ScriptSource.class));
        verify(scriptSourceMapper, never()).updateById(any(ScriptSource.class));
    }

    @Test
    @DisplayName("导入脚本：覆盖前保留旧内容快照")
    void should_snapshot_existing_content_before_overwrite_import() {
        ScriptSource existing = existing();
        existing.setContent("old content");
        when(scriptSourceMapper.selectOne(any())).thenReturn(existing);
        when(scriptSourceMapper.updateById(any(ScriptSource.class))).thenReturn(1);

        ScriptSource imported = service.importScript(SCRIPT_CONTENT, true);

        assertEquals(SCRIPT_CONTENT, imported.getContent());
        verify(historyMapper).insert(any(ScriptSourceHistory.class));
        verify(scriptSourceMapper).updateById(any(ScriptSource.class));
    }

    @Test
    @DisplayName("导入脚本：静态扫描不通过时拒绝")
    void should_reject_import_when_static_analysis_fails() {
        when(staticAnalyzer.analyze(any()))
                .thenReturn(StaticAnalysisResult.fail(List.of("forbidden")));

        assertThrows(BusinessException.class, () -> service.importScript(SCRIPT_CONTENT, false));

        verify(scriptSourceMapper, never()).insert(any(ScriptSource.class));
    }

    @Test
    @DisplayName("停用源：状态写入 DISABLED")
    void should_disable_source() {
        when(scriptSourceMapper.selectById(1L)).thenReturn(existing());
        when(scriptSourceMapper.updateById(any(ScriptSource.class))).thenReturn(1);
        ArgumentCaptor<ScriptSource> captor = ArgumentCaptor.forClass(ScriptSource.class);

        assertTrue(service.updateStatus(1L, ScriptSourceStatusEnum.DISABLED));

        verify(scriptSourceMapper).updateById(captor.capture());
        assertEquals("DISABLED", captor.getValue().getStatus());
    }

    @Test
    @DisplayName("删除源：按主键删除")
    void should_delete_source() {
        when(scriptSourceMapper.selectById(1L)).thenReturn(existing());
        when(scriptSourceMapper.deleteById(1L)).thenReturn(1);

        assertTrue(service.delete(1L));

        verify(scriptSourceMapper).deleteById(1L);
    }
}
