package com.elaina.search.datasource;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.PageRequest;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.dto.search.SearchFilters;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;

import org.apache.commons.lang3.StringUtils;
import lombok.extern.slf4j.Slf4j;

/**
 * 脚本型数据源模板：脚本筛选、失败冷却、并发分片、合并交错与分页总数计算。
 * 图集与作品数据源只负责把脚本输出映射为各自模型，复用同一套编排逻辑。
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

    /**
     * 单次请求允许的最大页码与页大小，复用通用分页上限，避免前端传入极端值
     * 导致脚本被调用几十次或下标计算溢出。
     */
    private static final long MAX_PAGE_NUMBER = PageRequest.MAX_CURRENT;

    private static final long MAX_PAGE_SIZE = PageRequest.MAX_PAGE_SIZE;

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
        // 页码和页大小来自前端，先收敛到可控范围：过大的页大小会让“每源取整页”变成
        // 几十次脚本调用，过大的页码会让下标计算溢出。
        long pageNum = Math.max(1L, Math.min(query.pageNum(), MAX_PAGE_NUMBER));
        long pageSize = Math.max(1L, Math.min(query.pageSize(), MAX_PAGE_SIZE));
        SearchContext context = query.context();
        List<String> sources = query.sources();
        List<ScriptDefinition> definitions = scriptRegistry.getDefinitions().stream()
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
        int window = (int) Math.min(pageSize, MAX_ITEMS_PER_SCRIPT);
        long start = (pageNum - 1) * pageSize;
        Map<String, Object> scriptFilters = toScriptFilters(query.filters());
        scriptFilters.put("pageSize", window);
        Map<String, Object> opts = Map.of("filters", scriptFilters);

        // 先取每个脚本的第一页：既可能直接用于本页，也用来判定脚本总条数。
        // 总条数全部已知时按“跳过已耗尽来源”的真实轮转下标分页，来源长度不一致也不会丢条目；
        // 总条数未知时退回按来源数均分的近似下标，至少不重复、不越界。
        List<SourceState<T>> states = new ArrayList<>();
        long knownTotal = 0L;
        boolean allLengthsKnown = true;
        for (ScriptDefinition definition : definitions) {
            try {
                Map<String, Object> result = scriptRegistry.invokeSearch(
                        definition.meta().getName(), searchText, 1, opts, context);
                List<T> items = capItems(normalize(result, definition));
                Long length = resolveLength(result, items, window);
                states.add(new SourceState<>(definition, items, length));
                if (length != null) {
                    knownTotal = Math.min(maxTotal, knownTotal + length);
                } else {
                    allLengthsKnown = false;
                }
            } catch (ScriptExecutionException e) {
                // 单个脚本失败只记日志、跳过本脚本，其余脚本结果照常返回。
                // 这里不向上抛，是因为一次聚合页不该被某一个不稳定的脚本整体拖垮；
                // 连续失败次数由注册器维护，达到阈值后该脚本会进入冷却被直接过滤。
                log.warn("script source failed, type={}, script={}, reason={}",
                        type, definition.meta().getName(), e.getMessage());
            }
        }
        if (states.isEmpty()) {
            return page;
        }

        List<T> ordered;
        long total;
        if (allLengthsKnown) {
            ordered = compactedPage(states, start, pageSize, window, searchText, opts, context);
            total = knownTotal;
        } else {
            ordered = gridPage(states, start, pageSize, window, searchText, opts, context);
            long recordCount = ordered.size();
            total = knownTotal > 0
                    ? Math.max(knownTotal, recordCount)
                    : (pageNum - 1) * pageSize + recordCount
                            + ((long) recordCount >= pageSize ? pageSize : 0);
        }

        List<T> merged = afterMerge(ordered);
        if (!merged.isEmpty()) {
            page.setRecords(new ArrayList<>(merged));
        }
        page.setTotal(Math.max(total, merged.size()));
        return page;
    }

    /**
     * 总条数全部已知时的分页：轮转时跳过已经耗尽的来源。
     *
     * 第 i 个来源的第 j 条在合并流里的位置 = 前面所有轮次实际存在的条数之和
     * + 本轮的先后序号。来源之间长度可以不同，位置仍然唯一且单调，因此能准确反解
     * 每个来源需要取哪一段，不会出现“某一源只有 3 条、其它源从第 4 页开始全丢”的问题。
     */
    private List<T> compactedPage(List<SourceState<T>> states, long start, long limit,
                                  int window, String searchText, Map<String, Object> opts,
                                  SearchContext context) {
        long endExclusive = start + limit;
        List<RankedItem<T>> ranked = new ArrayList<>();
        for (int sourceIndex = 0; sourceIndex < states.size(); sourceIndex++) {
            SourceState<T> state = states.get(sourceIndex);
            // 用二分反解本来源在本页对应的局部下标区间，
            // 避免页码很大时从 0 开始逐条累加。
            long firstIndex = lowerBound(states, sourceIndex, start);
            long pageEndExclusive = lowerBound(states, sourceIndex, endExclusive);
            if (pageEndExclusive <= firstIndex) {
                continue;
            }
            long firstPage = Math.floorDiv(firstIndex, window) + 1;
            long lastPage = Math.floorDiv(pageEndExclusive - 1, window) + 1;
            for (long scriptPage = firstPage; scriptPage <= lastPage; scriptPage++) {
                List<T> items;
                try {
                    if (scriptPage == 1) {
                        items = state.firstPageItems();
                    } else {
                        items = fetchPage(state.definition(), searchText, scriptPage, opts, context);
                    }
                } catch (ScriptExecutionException e) {
                    log.warn("script source failed, type={}, script={}, reason={}",
                            type, state.definition().meta().getName(), e.getMessage());
                    break;
                }
                long pageOffset = (scriptPage - 1) * window;
                for (int itemIndex = 0; itemIndex < items.size(); itemIndex++) {
                    long localIndex = pageOffset + itemIndex;
                    if (localIndex < firstIndex || localIndex >= pageEndExclusive) {
                        continue;
                    }
                    ranked.add(new RankedItem<>(positionAt(states, sourceIndex, localIndex),
                            items.get(itemIndex)));
                }
                if (items.size() < window) {
                    // 短页说明该脚本已到末页，继续往后取只会得到空页。
                    break;
                }
            }
        }
        return extractPage(ranked, endExclusive - start);
    }

    /**
     * 总条数未知时的近似分页：假设所有来源等长，用“全局下标 = 局部下标 × 来源数 + 序号”切窗口。
     * 只用于无法判断长度的脚本；长度已知的路径会走 {@link #compactedPage}。
     */
    private List<T> gridPage(List<SourceState<T>> states, long start, long pageSize, int window,
                             String searchText, Map<String, Object> opts, SearchContext context) {
        int sourceCount = states.size();
        List<RankedItem<T>> ranked = new ArrayList<>();
        for (int sourceIndex = 0; sourceIndex < sourceCount; sourceIndex++) {
            SourceState<T> state = states.get(sourceIndex);
            // 每个来源在轮转序列里的起点不同（第 i 个来源从全局位置 i 开始），
            // 用 ceilDiv 把“全局窗口起点”换算成各来源的局部起点。
            long firstIndex = ceilDiv(start - sourceIndex, sourceCount);
            long endExclusive = ceilDiv(start + pageSize - sourceIndex, sourceCount);
            if (endExclusive <= firstIndex) {
                continue;
            }
            long firstPage = Math.floorDiv(firstIndex, window) + 1;
            long lastPage = Math.floorDiv(endExclusive - 1, window) + 1;
            for (long scriptPage = firstPage; scriptPage <= lastPage; scriptPage++) {
                List<T> items;
                try {
                    items = scriptPage == 1 ? state.firstPageItems()
                            : fetchPage(state.definition(), searchText, scriptPage, opts, context);
                } catch (ScriptExecutionException e) {
                    log.warn("script source failed, type={}, script={}, reason={}",
                            type, state.definition().meta().getName(), e.getMessage());
                    break;
                }
                long pageOffset = (scriptPage - 1) * window;
                for (int itemIndex = 0; itemIndex < items.size(); itemIndex++) {
                    long localIndex = pageOffset + itemIndex;
                    if (localIndex < firstIndex || localIndex >= endExclusive) {
                        continue;
                    }
                    ranked.add(new RankedItem<>(localIndex * sourceCount + sourceIndex,
                            items.get(itemIndex)));
                }
                if (items.size() < window) {
                    // 短页说明该脚本已到末页，再往后取会得到空页，也会让后续下标错位。
                    break;
                }
            }
        }
        return extractPage(ranked, pageSize);
    }

    private List<T> fetchPage(ScriptDefinition definition, String searchText, long pageNumber,
                              Map<String, Object> opts, SearchContext context)
            throws ScriptExecutionException {
        Map<String, Object> result = scriptRegistry.invokeSearch(definition.meta().getName(),
                searchText, pageNumber, opts, context);
        return capItems(normalize(result, definition));
    }

    private List<T> capItems(List<T> items) {
        if (items == null) {
            return List.of();
        }
        return items.size() > MAX_ITEMS_PER_SCRIPT
                ? new ArrayList<>(items.subList(0, MAX_ITEMS_PER_SCRIPT)) : items;
    }

    private List<T> extractPage(List<RankedItem<T>> ranked, long limit) {
        ranked.sort(Comparator.comparingLong(RankedItem::globalIndex));
        List<T> ordered = new ArrayList<>(Math.min(ranked.size(), (int) limit));
        for (RankedItem<T> item : ranked) {
            if (ordered.size() >= limit) {
                break;
            }
            ordered.add(item.item());
        }
        return ordered;
    }

    /**
     * 第 index 个来源的第 localIndex 条在合并流里的位置。
     */
    private long positionAt(List<SourceState<T>> states, int index, long localIndex) {
        long before = 0L;
        for (SourceState<T> state : states) {
            before += Math.min(state.length(), localIndex);
        }
        long rank = 0L;
        for (int i = 0; i < index; i++) {
            if (states.get(i).length() > localIndex) {
                rank++;
            }
        }
        return before + rank;
    }

    /**
     * 二分查找第一个合并位置 >= target 的局部下标；找不到时返回该来源长度。
     */
    private long lowerBound(List<SourceState<T>> states, int index, long target) {
        long low = 0L;
        long high = states.get(index).length();
        while (low < high) {
            long middle = low + (high - low) / 2;
            if (positionAt(states, index, middle) >= target) {
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        return low;
    }

    /**
     * 从脚本返回里推断该脚本的总条数；推断不出时返回 null。
     * 三种口径：total（直接条数）、totalPages（页数 × 页大小）、hasNext=false（第一页就是末页）。
     */
    private Long resolveLength(Map<String, Object> result, List<T> firstPageItems, int window) {
        Long total = asLong(result == null ? null : result.get("total"));
        if (total != null) {
            return Math.min(maxTotal, Math.max(0L, total));
        }
        Long totalPages = asLong(result == null ? null : result.get("totalPages"));
        if (totalPages != null) {
            long pages = Math.max(0L, totalPages);
            // 先按页大小换算，避免异常脚本给出超大页数时乘法溢出。
            if (pages > maxTotal / Math.max(1, window)) {
                return maxTotal;
            }
            return Math.min(maxTotal, pages * window);
        }
        Boolean hasNext = asBoolean(result == null ? null : result.get("hasNext"));
        if (Boolean.FALSE.equals(hasNext)) {
            return (long) firstPageItems.size();
        }
        return null;
    }

    /**
     * 向上取整的整数除法；被除数为负时也按数学习惯取整（页码可能从 0 之前的窗口开始）。
     */
    private static long ceilDiv(long dividend, long divisor) {
        return -Math.floorDiv(-dividend, divisor);
    }

    @Override
    public List<SourceOption> listSources() {
        return scriptRegistry.getDefinitions().stream()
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
        return StringUtils.isBlank(displayName) ? definition.meta().getName() : displayName;
    }

    /**
     * 带合并位置的条目：位置 = 跳过已耗尽来源后的真实轮转下标。
     */
    private record RankedItem<V>(long globalIndex, V item) {
    }

    /**
     * 单个脚本的第一页数据与总条数；length 为 null 表示脚本没有暴露长度。
     */
    private record SourceState<V>(ScriptDefinition definition, List<V> firstPageItems, Long length) {
    }

    private Long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && StringUtils.isNotBlank(text)) {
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
