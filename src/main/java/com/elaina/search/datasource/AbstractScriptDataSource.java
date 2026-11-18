package com.elaina.search.datasource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.dto.search.SearchFilters;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;

import lombok.extern.slf4j.Slf4j;

/**
 * 脚本型数据源模板：脚本筛选、失败冷却、并发分片、合并交错与分页总数计算。
 * 图集与作品数据源只负责把脚本输出映射为各自模型，不再各自复制一套编排逻辑。
 *
 * @param <T> 数据源结果类型
 * @author elaina
 */
@Slf4j
public abstract class AbstractScriptDataSource<T> implements TypedDataSource<T> {

    /**
     * 单脚本单页最多返回条数，防止异常脚本挤占合并结果。
     */
    private static final int MAX_ITEMS_PER_SCRIPT = 50;

    private final String type;

    private final ScriptRegistry scriptRegistry;

    private final int failureSkipThreshold;

    private final long failureSkipCooldownMillis;

    private final long maxTotal;

    protected AbstractScriptDataSource(String type, ScriptRegistry scriptRegistry,
                                       int failureSkipThreshold, int failureSkipCooldownMinutes) {
        this(type, scriptRegistry, failureSkipThreshold, failureSkipCooldownMinutes, Long.MAX_VALUE);
    }

    protected AbstractScriptDataSource(String type, ScriptRegistry scriptRegistry,
                                       int failureSkipThreshold, int failureSkipCooldownMinutes,
                                       long maxTotal) {
        this.type = type;
        this.scriptRegistry = scriptRegistry;
        this.failureSkipThreshold = Math.max(1, failureSkipThreshold);
        this.failureSkipCooldownMillis = Math.max(0, failureSkipCooldownMinutes) * 60_000L;
        this.maxTotal = Math.max(0L, maxTotal);
    }

    @Override
    public final String getType() {
        return type;
    }

    @Override
    public final IPage<T> doSearch(SearchQuery query) {
        String searchText = query.searchText();
        long pageNum = query.pageNum();
        long pageSize = query.pageSize();
        SearchContext context = query.context();
        List<String> sources = query.sources();
        List<ScriptDefinition> definitions = scriptRegistry.getAccessibleDefinitions(context).stream()
                .filter(definition -> definition.meta().getSearchType().equals(type))
                .filter(definition -> sources == null || sources.isEmpty()
                        || sources.contains(definition.meta().getName()))
                .filter(definition -> !scriptRegistry.isCoolingDown(definition.meta().getName(),
                        failureSkipThreshold, failureSkipCooldownMillis))
                .toList();
        Page<T> page = new Page<>(pageNum, pageSize);
        if (definitions.isEmpty()) {
            log.warn("script datasource has no accessible scripts, type={}, sources={}", type, sources);
            return page;
        }
        int perScriptSize = (int) Math.max(1, (pageSize + definitions.size() - 1) / definitions.size());
        Map<String, Object> scriptFilters = toScriptFilters(query.filters());
        scriptFilters.put("pageSize", perScriptSize);
        Map<String, Object> opts = Map.of("filters", scriptFilters);

        List<List<T>> perScript = new ArrayList<>();
        boolean totalKnown = false;
        long knownTotal = 0L;
        for (ScriptDefinition definition : definitions) {
            try {
                Map<String, Object> result = scriptRegistry.invokeSearch(
                        definition.meta().getName(), searchText, pageNum, opts, context);
                List<T> items = normalize(result, definition);
                if (items.size() > MAX_ITEMS_PER_SCRIPT) {
                    items = new ArrayList<>(items.subList(0, MAX_ITEMS_PER_SCRIPT));
                }
                perScript.add(items);
                Long total = asLong(result == null ? null : result.get("total"));
                Long totalPages = asLong(result == null ? null : result.get("totalPages"));
                Boolean hasNext = asBoolean(result == null ? null : result.get("hasNext"));
                if (total != null) {
                    knownTotal = Math.min(maxTotal, knownTotal + Math.max(0L, total));
                    totalKnown = true;
                } else if (totalPages != null) {
                    long pages = Math.min(maxTotal, Math.max(0L, totalPages));
                    knownTotal = Math.min(maxTotal, knownTotal + pages * perScriptSize);
                    totalKnown = true;
                } else if (Boolean.FALSE.equals(hasNext)) {
                    knownTotal = Math.min(maxTotal,
                            knownTotal + (pageNum - 1) * perScriptSize + items.size());
                    totalKnown = true;
                }
            } catch (ScriptExecutionException e) {
                log.warn("script source failed, type={}, script={}, reason={}",
                        type, definition.meta().getName(), e.getMessage());
            }
        }

        List<T> merged = afterMerge(interleave(perScript));
        long recordCount = Math.min(merged.size(), pageSize);
        if (recordCount > 0) {
            page.setRecords(new ArrayList<>(merged.subList(0, (int) recordCount)));
        }
        if (totalKnown) {
            page.setTotal(Math.max(knownTotal, recordCount));
        } else {
            boolean hasMore = (long) merged.size() >= pageSize;
            page.setTotal((pageNum - 1) * pageSize + recordCount + (hasMore ? pageSize : 0));
        }
        return page;
    }

    @Override
    public List<SourceOption> listSources(SearchContext context) {
        return scriptRegistry.getAccessibleDefinitions(context).stream()
                .filter(definition -> definition.meta().getSearchType().equals(type))
                .map(definition -> new SourceOption(definition.meta().getName(),
                        displayNameOf(definition)))
                .toList();
    }

    /**
     * 把单个脚本的返回映射为条目列表，实现类负责字段解析与模型组装。
     */
    protected abstract List<T> normalize(Map<String, Object> result, ScriptDefinition definition);

    /**
     * 合并后的后处理钩子，默认原样返回。
     */
    protected List<T> afterMerge(List<T> merged) {
        return merged;
    }

    /**
     * 统一筛选条件转脚本参数，未提供时返回可变空表。
     */
    protected final Map<String, Object> toScriptFilters(SearchFilters filters) {
        return filters == null ? new LinkedHashMap<>() : new LinkedHashMap<>(filters.toScriptFilters());
    }

    /**
     * 脚本展示名，缺省回退到脚本名。
     */
    protected final String displayNameOf(ScriptDefinition definition) {
        String displayName = definition.meta().getDisplayName();
        return displayName == null || displayName.isBlank() ? definition.meta().getName() : displayName;
    }

    private List<T> interleave(List<List<T>> perScript) {
        int max = 0;
        for (List<T> list : perScript) {
            max = Math.max(max, list.size());
        }
        List<T> merged = new ArrayList<>();
        for (int i = 0; i < max; i++) {
            for (List<T> list : perScript) {
                if (i < list.size()) {
                    merged.add(list.get(i));
                }
            }
        }
        return merged;
    }

    private Long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Boolean asBoolean(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text) {
            return "true".equalsIgnoreCase(text.trim());
        }
        return null;
    }
}
