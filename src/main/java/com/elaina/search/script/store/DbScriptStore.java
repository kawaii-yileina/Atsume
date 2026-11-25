package com.elaina.search.script.store;

import java.util.ArrayList;
import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.elaina.search.mapper.script.ScriptSourceMapper;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.enums.ScriptSourceStatusEnum;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 数据库脚本存储（A4.1 §9.9）：从 script_source 装载 ACTIVE 源。
 *
 * @author elaina
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@Slf4j
@RequiredArgsConstructor
public class DbScriptStore implements ScriptStore {

    private final ScriptSourceMapper scriptSourceMapper;

    @Override
    public String origin() {
        return "db";
    }

    @Override
    public List<StoredScript> loadAll() {
        List<ScriptSource> rows = scriptSourceMapper.selectList(new LambdaQueryWrapper<ScriptSource>()
                .eq(ScriptSource::getStatus, ScriptSourceStatusEnum.ACTIVE.getValue()));
        List<StoredScript> scripts = new ArrayList<>();
        for (ScriptSource row : rows) {
            scripts.add(new StoredScript(row.getContent(), "db:script_source/" + row.getId()));
        }
        return scripts;
    }
}
