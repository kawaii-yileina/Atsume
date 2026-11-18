package com.elaina.search.service.work;
import com.elaina.search.model.entity.user.User;

import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.utils.http.SafeHttpClientFactory;
import com.elaina.search.utils.http.SsrfUtils;
import com.elaina.search.cache.WorkDetailCache;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.manager.WorkGroupLookup;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.WorkItem;
import com.elaina.search.model.WorkResource;
import com.elaina.search.model.WorkSource;
import com.elaina.search.model.WorkUnit;
import com.elaina.search.model.vo.animeVO.AnimeMetaVO;
import com.elaina.search.model.vo.work.WorkDetailVO;
import com.elaina.search.model.vo.work.WorkSourceStreamVO;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.error.ScriptNoDetailException;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.utils.text.UrlNormalizer;
import com.elaina.search.utils.http.NetUtils;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 连续内容详情服务。
 *
 * 首版只执行已加载脚本的 detail(url)，返回作品摘要、章节/剧集列表和外链资源，
 * 不抓取正文、不托管视频。
 *
 * @author elaina
 */
@Service
@Slf4j
public class WorkDetailService {

    private static final Set<String> WORK_TYPES = Set.of(
            SearchTypeEnum.NOVEL.getValue(),
            SearchTypeEnum.COMIC.getValue(),
            SearchTypeEnum.ANIME.getValue(),
            SearchTypeEnum.DRAMA.getValue());

    private final ScriptProperties scriptProperties;

    private final ScriptRegistry scriptRegistry;

    private final WorkGroupLookup workGroupLookup;

    private final WorkDetailCache detailCache;

    private final AnimeMetadataService animeMetadataService;

    public WorkDetailService(ScriptProperties scriptProperties, ScriptRegistry scriptRegistry) {
        this(scriptProperties, scriptRegistry, null, null, null);
    }

    @Autowired
    public WorkDetailService(ScriptProperties scriptProperties, ScriptRegistry scriptRegistry,
                             WorkGroupLookup workGroupLookup, WorkDetailCache detailCache,
                             AnimeMetadataService animeMetadataService) {
        this.scriptProperties = scriptProperties;
        this.scriptRegistry = scriptRegistry;
        this.workGroupLookup = workGroupLookup;
        this.detailCache = detailCache;
        this.animeMetadataService = animeMetadataService;
    }

    public WorkDetailVO getWorkDetail(String workUrl, SearchContext context) {
        return getWorkDetail(workUrl, null, null, context);
    }

    public WorkDetailVO getWorkDetail(String workUrl, String title, String type,
                                      SearchContext context) {
        if (isBangumiSubject(workUrl)) {
            return getBangumiDetail(workUrl, context);
        }
        WorkDetailVO cached = detailCache == null ? null : detailCache.getDetail(workUrl, context);
        if (cached != null) {
            refreshMissingAnimeMeta(cached, context);
            return cached;
        }
        WorkItem grouped = resolveGroupedWork(title, type, workUrl, context);
        if (grouped != null && (workUrl == null || workUrl.isBlank())) {
            workUrl = firstSourceUrl(grouped);
            cached = detailCache == null ? null : detailCache.getDetail(workUrl, context);
            if (cached != null) {
                refreshMissingAnimeMeta(cached, context);
                return cached;
            }
        }
        URI uri = checkUrl(workUrl, context);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        for (ScriptDefinition definition : scriptRegistry.getAccessibleDefinitions(context)) {
            if (!WORK_TYPES.contains(definition.meta().getSearchType()) || !definition.declaresDetail()) {
                continue;
            }
            List<String> declaredHosts = definition.meta().getAllowedHosts();
            if (!NetUtils.hostAllowed(host, declaredHosts)) {
                continue;
            }
            try {
                Map<String, Object> result = scriptRegistry.invokeDetail(
                        definition.meta().getName(), uri.toString(), context);
                WorkDetailVO detail = toDetailVO(result, uri, definition);
                if (detail != null) {
                    if (grouped != null && grouped.getSources() != null) {
                        detail.getSummary().setSources(grouped.getSources());
                    }
                    enrichAnimeMeta(detail);
                    if (detailCache != null) {
                        detailCache.putDetail(uri.toString(), context, detail);
                    }
                    return detail;
                }
            } catch (ScriptNoDetailException e) {
                log.debug("work script has no detail, script={}", definition.meta().getName());
            } catch (ScriptExecutionException e) {
                log.warn("work detail failed, script={}, url={}, reason={}",
                        definition.meta().getName(), NetUtils.maskUrl(uri.toString()), e.getMessage());
            }
        }
        if (SearchTypeEnum.ANIME.getValue().equals(type) && animeMetadataService != null
                && title != null && !title.isBlank()) {
            AnimeMetaVO meta = animeMetadataService.getByTitle(title);
            if (meta != null && meta.getBangumiId() != null) {
                List<WorkSource> sources = grouped == null || grouped.getSources() == null
                        ? List.of() : grouped.getSources();
                return bangumiDetail(meta, bangumiUrl(meta.getBangumiId()), sources);
            }
        }
        throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "暂不支持该作品站点或详情为空");
    }

    private String bangumiUrl(long subjectId) {
        return "https://bgm.tv/subject/" + subjectId;
    }

    private WorkDetailVO getBangumiDetail(String workUrl, SearchContext context) {
        WorkDetailVO cached = detailCache == null ? null : detailCache.getDetail(workUrl, context);
        if (cached != null && cached.getSummary() != null
                && workUrl.equals(cached.getSummary().getDetailUrl())) {
            return cached;
        }
        long subjectId = bangumiSubjectId(workUrl);
        AnimeMetaVO meta = animeMetadataService == null ? null
                : animeMetadataService.getBySubjectId(subjectId);
        if (meta == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "Bangumi 番剧信息不存在");
        }
        WorkDetailVO detail = bangumiDetail(meta, workUrl, List.of());
        if (detailCache != null) {
            detailCache.putDetail(workUrl, context, detail);
        }
        return detail;
    }

    private WorkDetailVO bangumiDetail(AnimeMetaVO meta, String workUrl, List<WorkSource> sources) {
        String title = firstNonBlank(meta.getNameCn(), meta.getName());
        WorkItem summary = WorkItem.builder()
                .contentType(SearchTypeEnum.ANIME.getValue())
                .title(title)
                .originalTitle(meta.getName())
                .coverUrl(meta.getCoverUrl())
                .description(meta.getSummary())
                .tags(meta.getTags())
                .year(yearOf(meta.getAirDate()))
                .totalUnits(meta.getTotalEpisodes() == null ? null
                        : meta.getTotalEpisodes().longValue())
                .sourceName("Bangumi")
                .sourceUrl(workUrl)
                .detailUrl(workUrl)
                .sources(sources)
                .attributes(Map.of("bangumiId", meta.getBangumiId()))
                .build();
        return WorkDetailVO.builder()
                .summary(summary)
                .units(List.of())
                .resources(List.of())
                .animeMeta(meta)
                .build();
    }

    private Integer yearOf(String date) {
        if (date == null || date.length() < 4) {
            return null;
        }
        try {
            return Integer.parseInt(date.substring(0, 4));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private boolean isBangumiSubject(String workUrl) {
        if (workUrl == null || workUrl.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(workUrl.trim());
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            return ("bgm.tv".equals(host) || "www.bgm.tv".equals(host)
                    || "bangumi.tv".equals(host))
                    && uri.getPath() != null && uri.getPath().matches("/subject/\\d+/?");
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private long bangumiSubjectId(String workUrl) {
        try {
            String path = URI.create(workUrl).getPath();
            String digits = path == null ? "" : path.replaceAll("[^0-9]", "");
            return Long.parseLong(digits);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "Bangumi 番剧地址不合法");
        }
    }

    private void refreshMissingAnimeMeta(WorkDetailVO detail, SearchContext context) {
        if (detail.getAnimeMeta() != null || detail.getSummary() == null
                || animeMetadataService == null) {
            return;
        }
        enrichAnimeMeta(detail);
        if (detail.getAnimeMeta() != null && detailCache != null) {
            detailCache.putDetail(detail.getSummary().getDetailUrl(), context, detail);
        }
    }

    private void enrichAnimeMeta(WorkDetailVO detail) {
        if (animeMetadataService == null || detail.getSummary() == null
                || !SearchTypeEnum.ANIME.getValue().equals(detail.getSummary().getContentType())) {
            return;
        }
        var meta = animeMetadataService.getByTitle(detail.getSummary().getTitle());
        detail.setAnimeMeta(meta);
        if (meta == null) {
            return;
        }
        if (meta.getCoverUrl() != null && !meta.getCoverUrl().isBlank()) {
            detail.getSummary().setCoverUrl(meta.getCoverUrl());
        }
        if (meta.getSummary() != null && !meta.getSummary().isBlank()) {
            detail.getSummary().setDescription(meta.getSummary());
        }
        String title = firstNonBlank(meta.getNameCn(), meta.getName());
        if (title != null && !title.isBlank()) {
            detail.getSummary().setTitle(title);
        }
        if (meta.getName() != null && !meta.getName().isBlank()) {
            detail.getSummary().setOriginalTitle(meta.getName());
        }
    }

    /**
     * 逐个发现并探测播放源。每完成一个来源立即回调一次，调用方负责流式返回给前端。
     */
    public void streamSources(String title, String type, SearchContext context,
                              Consumer<WorkSourceStreamVO> consumer) {
        WorkItem grouped = resolveGroupedWork(title, type, null, context);
        if (grouped == null || grouped.getSources() == null || grouped.getSources().isEmpty()) {
            return;
        }
        List<WorkSource> sources = grouped.getSources();
        for (WorkSource source : sources) {
            consumer.accept(sourceEvent("DISCOVERED", source, null, 0, null, List.of(), List.of()));
        }
        for (WorkSource source : sources) {
            consumer.accept(probeSource(source, type, context));
        }
    }

    private WorkSourceStreamVO probeSource(WorkSource source, String type, SearchContext context) {
        long started = System.currentTimeMillis();
        ScriptDefinition definition = findDefinition(source, type, context);
        if (definition == null) {
            return sourceEvent("FAILED", source, false, 0, "未找到对应脚本", List.of(), List.of());
        }
        try {
            List<WorkUnit> units = List.of();
            List<WorkResource> resources = List.of();
            String probeUrl = null;
            WorkDetailVO cached = detailCache == null ? null
                    : detailCache.getDetail(source.getDetailUrl(), context);
            if (cached != null) {
                units = cached.getUnits() == null ? List.of() : cached.getUnits();
                resources = cached.getResources() == null ? List.of() : cached.getResources();
                probeUrl = firstPlayableUrl(cached);
            }
            if (probeUrl == null) {
                Map<String, Object> detail = scriptRegistry.invokeDetail(
                        definition.meta().getName(), source.getDetailUrl(), context);
                units = toUnits(detail.get("units"));
                resources = toResources(detail.get("resources"));
                probeUrl = firstPlayableUrl(detail);
            }
            if (probeUrl == null) {
                evictIfInvalid(source, context);
                return sourceEvent("FAILED", source, false,
                        System.currentTimeMillis() - started, "未解析到剧集地址", units, resources);
            }
            int status = probeHttp(probeUrl, definition);
            boolean available = status == 200 || status == 206;
            if (!available) {
                evictIfInvalid(source, context);
            }
            return sourceEvent(available ? "READY" : "FAILED", source, available,
                    System.currentTimeMillis() - started,
                    available ? "可用" : "HTTP " + status, units, resources);
        } catch (Exception e) {
            evictIfInvalid(source, context);
            log.warn("source probe failed, source={}, detailUrl={}, reason={}",
                    source.getSourceName(), source.getDetailUrl(),
                    e.getClass().getSimpleName() + ": " + e.getMessage());
            return sourceEvent("FAILED", source, false,
                    System.currentTimeMillis() - started, "探测失败", List.of(), List.of());
        }
    }

    private WorkSourceStreamVO sourceEvent(String stage, WorkSource source, Boolean available,
                                           long latencyMs, String message,
                                           List<WorkUnit> units, List<WorkResource> resources) {
        return WorkSourceStreamVO.builder()
                .stage(stage)
                .sourceName(source.getSourceName() == null ? "未知来源" : source.getSourceName())
                .scriptName(source.getScriptName())
                .sourceUrl(source.getSourceUrl())
                .detailUrl(source.getDetailUrl())
                .available(available)
                .latencyMs(latencyMs)
                .message(message)
                .units(units)
                .resources(resources)
                .build();
    }

    private ScriptDefinition findDefinition(WorkSource source, String type, SearchContext context) {
        String host = hostOf(source.getDetailUrl());
        for (ScriptDefinition definition : scriptRegistry.getAccessibleDefinitions(context)) {
            if (!type.equals(definition.meta().getSearchType())) {
                continue;
            }
            if (source.getScriptName() != null
                    && source.getScriptName().equals(definition.meta().getName())) {
                return definition;
            }
            List<String> hosts = definition.meta().getAllowedHosts();
            if (host != null && hosts != null
                    && hosts.stream().anyMatch(item -> item.equalsIgnoreCase(host))) {
                return definition;
            }
        }
        return null;
    }

    private void evictIfInvalid(WorkSource source, SearchContext context) {
        if (detailCache != null) {
            detailCache.evictDetail(source.getDetailUrl(), context);
        }
    }

    private String firstPlayableUrl(WorkDetailVO detail) {
        if (detail == null) {
            return null;
        }
        for (WorkUnit unit : detail.getUnits() == null ? List.<WorkUnit>of() : detail.getUnits()) {
            if (unit.getUrl() != null && UrlNormalizer.isHttpUrl(unit.getUrl())) {
                return unit.getUrl();
            }
        }
        for (WorkResource resource : detail.getResources() == null
                ? List.<WorkResource>of() : detail.getResources()) {
            if (resource.getUrl() != null) {
                return resource.getUrl();
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private String firstPlayableUrl(Map<String, Object> detail) {
        if (detail == null) {
            return null;
        }
        for (WorkUnit unit : toUnits(detail.get("units"))) {
            if (unit.getUrl() != null && UrlNormalizer.isHttpUrl(unit.getUrl())) {
                return unit.getUrl();
            }
        }
        for (WorkResource resource : toResources(detail.get("resources"))) {
            if (resource.getUrl() != null) {
                return resource.getUrl();
            }
        }
        return null;
    }

    private int probeHttp(String url, ScriptDefinition definition) throws Exception {
        validateProbeUrl(url, definition);
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(4))
                .followRedirects(HttpClient.Redirect.NEVER);
        ProxySelector selector = SafeHttpClientFactory.createProxySelector(
                scriptProperties.getProxyHost(), scriptProperties.getProxyPort(),
                scriptProperties.getProxyBypassHosts());
        if (selector != null) {
            builder.proxy(selector);
        }
        if (SafeHttpClientFactory.sslContext() != null) {
            builder.sslContext(SafeHttpClientFactory.sslContext());
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(4))
                .header("Range", "bytes=0-0")
                .header("User-Agent", "NexusSearch/1.0")
                .GET()
                .build();
        HttpResponse<Void> response = builder.build().send(request,
                HttpResponse.BodyHandlers.discarding());
        return response.statusCode();
    }

    private void validateProbeUrl(String url, ScriptDefinition definition) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "探测地址不合法");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost();
        if (!("http".equals(scheme) || "https".equals(scheme)) || host == null
                || !SsrfUtils.isPublicAddress(host)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "探测地址不合法");
        }
        List<String> hosts = definition.meta().getAllowedHosts();
        if (!NetUtils.hostAllowed(host, hosts)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "探测地址不在脚本白名单内");
        }
    }

    private String hostOf(String url) {
        try {
            return URI.create(url).getHost();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private WorkItem resolveGroupedWork(String title, String type, String workUrl,
                                        SearchContext context) {
        if (workGroupLookup == null || title == null || title.isBlank()
                || type == null || !WORK_TYPES.contains(type)) {
            return null;
        }
        return workGroupLookup.find(title, type, workUrl, context);
    }

    private boolean containsSource(WorkItem item, String workUrl) {
        if (workUrl == null || item.getSources() == null) {
            return false;
        }
        return item.getSources().stream().anyMatch(source ->
                workUrl.equals(source.getDetailUrl()) || workUrl.equals(source.getSourceUrl()));
    }

    private String firstSourceUrl(WorkItem item) {
        if (item.getSources() != null) {
            for (WorkSource source : item.getSources()) {
                if (source.getDetailUrl() != null && !source.getDetailUrl().isBlank()) {
                    return source.getDetailUrl();
                }
            }
        }
        return item.getDetailUrl();
    }

    private String normalizeTitle(String title) {
        return title == null ? "" : title.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}，。！？、：；（）【】《》·]+", "");
    }

    private URI checkUrl(String workUrl, SearchContext context) {
        if (workUrl == null || workUrl.isBlank()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "作品地址不能为空");
        }
        URI uri;
        try {
            uri = URI.create(workUrl.trim());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "作品地址不合法");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!("http".equals(scheme) || "https".equals(scheme))) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "作品地址协议不合法");
        }
        if (host.isBlank()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "作品地址不合法");
        }
        if (!SsrfUtils.isPublicAddress(host)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "作品来源不能是内网地址");
        }
        if (!isHostAllowed(host, context)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "作品来源不在白名单内");
        }
        return uri;
    }

    private boolean isHostAllowed(String host, SearchContext context) {
        Set<String> allowed = new LinkedHashSet<>();
        for (String item : scriptProperties.getAllowedHosts()) {
            allowed.add(item.toLowerCase(Locale.ROOT));
        }
        for (ScriptDefinition definition : scriptRegistry.getAccessibleDefinitions(context)) {
            if (!WORK_TYPES.contains(definition.meta().getSearchType())
                    || definition.meta().getAllowedHosts() == null) {
                continue;
            }
            for (String item : definition.meta().getAllowedHosts()) {
                if (item != null && !item.isBlank()) {
                    allowed.add(item.toLowerCase(Locale.ROOT));
                }
            }
        }
        return NetUtils.hostAllowed(host, allowed);
    }

    @SuppressWarnings("unchecked")
    private WorkDetailVO toDetailVO(Map<String, Object> result, URI uri,
                                    ScriptDefinition definition) {
        if (result == null) {
            return null;
        }
        Map<String, Object> summaryMap = result.get("summary") instanceof Map
                ? (Map<String, Object>) result.get("summary") : result;
        WorkItem summary = toWorkItem(summaryMap, uri, definition);
        if (summary == null) {
            return null;
        }
        return WorkDetailVO.builder()
                .summary(summary)
                .units(toUnits(result.get("units")))
                .resources(toResources(result.get("resources")))
                .build();
    }

    @SuppressWarnings("unchecked")
    private WorkItem toWorkItem(Map<String, Object> item, URI uri, ScriptDefinition definition) {
        if (item == null) {
            return null;
        }
        String title = asString(item.get("title"));
        if (title == null || title.isBlank()) {
            return null;
        }
        String sourceName = definition.meta().getDisplayName() == null
                || definition.meta().getDisplayName().isBlank()
                ? definition.meta().getName() : definition.meta().getDisplayName();
        String contentType = asString(item.get("contentType"));
        if (contentType == null || contentType.isBlank()) {
            contentType = definition.meta().getSearchType();
        }
        Object rawAttributes = item.get("attributes");
        Map<String, Object> attributes = rawAttributes instanceof Map
                ? new LinkedHashMap<>((Map<String, Object>) rawAttributes) : Map.of();
        return WorkItem.builder()
                .contentType(contentType.toLowerCase(Locale.ROOT))
                .title(title)
                .originalTitle(asString(item.get("originalTitle")))
                .coverUrl(safeUrl(firstNonBlank(asString(item.get("coverUrl")),
                        asString(item.get("cover")), asString(item.get("thumbUrl")))))
                .description(firstNonBlank(asString(item.get("description")),
                        asString(item.get("summary")), asString(item.get("synopsis"))))
                .author(asString(item.get("author")))
                .artist(asString(item.get("artist")))
                .tags(asStringList(item.get("tags")))
                .status(asString(item.get("status")))
                .year(asInt(item.get("year")))
                .region(asString(item.get("region")))
                .language(asString(item.get("language")))
                .totalUnits(asLong(item.get("totalUnits")))
                .latestUnit(asString(item.get("latestUnit")))
                .updatedAt(asString(item.get("updatedAt")))
                .sourceName(sourceName)
                .sourceUrl(safeUrl(firstNonBlank(asString(item.get("sourceUrl")), uri.toString())))
                .detailUrl(uri.toString())
                .attributes(attributes)
                .build();
    }

    @SuppressWarnings("unchecked")
    private List<WorkUnit> toUnits(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<WorkUnit> units = new ArrayList<>();
        for (Object raw : list) {
            if (!(raw instanceof Map)) {
                continue;
            }
            Map<String, Object> unit = (Map<String, Object>) raw;
            String title = asString(unit.get("title"));
            if (title == null || title.isBlank()) {
                continue;
            }
            units.add(WorkUnit.builder()
                    .type(asString(unit.get("type")))
                    .index(asInt(unit.get("index")))
                    .title(title)
                    .url(safeUrl(asString(unit.get("url"))))
                    .publishedAt(asString(unit.get("publishedAt")))
                    .parentIndex(asInt(unit.get("parentIndex")))
                    .build());
        }
        return units;
    }

    @SuppressWarnings("unchecked")
    private List<WorkResource> toResources(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<WorkResource> resources = new ArrayList<>();
        for (Object raw : list) {
            if (!(raw instanceof Map)) {
                continue;
            }
            Map<String, Object> resource = (Map<String, Object>) raw;
            String url = safeUrl(asString(resource.get("url")));
            if (url == null) {
                continue;
            }
            resources.add(WorkResource.builder()
                    .kind(asString(resource.get("kind")))
                    .url(url)
                    .language(asString(resource.get("language")))
                    .quality(asString(resource.get("quality")))
                    .official(Boolean.TRUE.equals(resource.get("official")))
                    .build());
        }
        return resources;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String asString(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() || "null".equals(text) ? null : text;
    }

    private String safeUrl(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return UrlNormalizer.isHttpUrl(value) ? value : null;
    }

    private Integer asInt(Object value) {
        Long number = asLong(value);
        return number == null ? null : number.intValue();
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

    private List<String> asStringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> tags = new ArrayList<>();
        for (Object raw : list) {
            String tag = asString(raw);
            if (tag != null && !tag.isBlank()) {
                tags.add(tag);
            }
            if (tags.size() >= 10) {
                break;
            }
        }
        return tags;
    }
}
