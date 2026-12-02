package com.elaina.search.service.work;

import java.net.URI;
import java.util.*;
import java.util.function.Consumer;

import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.utils.http.SafeHttpClientFactory;
import com.elaina.search.utils.http.NetUtils;
import com.elaina.search.utils.http.egress.EgressRequest;
import com.elaina.search.utils.http.egress.EgressResponse;
import com.elaina.search.utils.http.egress.EgressTransport;
import com.elaina.search.utils.http.egress.OkHttpEgressTransport;
import com.elaina.search.utils.http.policy.RedirectPolicy;
import com.elaina.search.utils.http.policy.RedirectRunner;
import com.elaina.search.utils.http.policy.UrlMessages;
import com.elaina.search.utils.http.policy.UrlPolicy;
import com.elaina.search.utils.http.policy.UrlRejectedException;
import com.elaina.search.utils.http.policy.UrlSafety;
import com.elaina.search.cache.WorkDetailCache;
import com.elaina.search.config.script.ScriptLimits;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.manager.WorkGroupLookup;
import com.elaina.search.model.captcha.CaptchaChallengeCollector;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.captcha.CaptchaChallengeVO;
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
import com.elaina.search.script.health.ScriptFailureKind;
import com.elaina.search.script.health.ScriptHealthMonitor;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.health.ScriptStage;
import com.elaina.search.utils.text.UrlNormalizer;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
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

    /** 播放地址探测最多跟随的跳转次数，与视频代理保持一致。 */
    private static final int MAX_PROBE_REDIRECTS = 3;

    /** 探测只确认可播放性，超时比正式播放短。 */
    private static final long PROBE_TIMEOUT_MILLIS = 4_000L;

    private final ScriptProperties scriptProperties;

    /** 探测用传输层按需创建并复用；每次探测都新建客户端会反复加载 TLS 与代理配置。 */
    private volatile EgressTransport probeTransportCache;

    private final ScriptRegistry scriptRegistry;

    private final WorkGroupLookup workGroupLookup;

    private final WorkDetailCache detailCache;

    private final AnimeMetadataService animeMetadataService;

    private final ScriptHealthMonitor healthMonitor;

    public WorkDetailService(ScriptProperties scriptProperties, ScriptRegistry scriptRegistry,
                             WorkGroupLookup workGroupLookup, WorkDetailCache detailCache,
                             AnimeMetadataService animeMetadataService) {
        this(scriptProperties, scriptRegistry, workGroupLookup, detailCache,
                animeMetadataService, null);
    }

    @Autowired
    public WorkDetailService(ScriptProperties scriptProperties, ScriptRegistry scriptRegistry,
                             WorkGroupLookup workGroupLookup, WorkDetailCache detailCache,
                             AnimeMetadataService animeMetadataService,
                             ScriptHealthMonitor healthMonitor) {
        this.scriptProperties = scriptProperties;
        this.scriptRegistry = scriptRegistry;
        this.workGroupLookup = workGroupLookup;
        this.detailCache = detailCache;
        this.animeMetadataService = animeMetadataService;
        this.healthMonitor = healthMonitor;
    }

    public WorkDetailVO getWorkDetail(String workUrl, SearchContext context) {
        return getWorkDetail(workUrl, null, null, context);
    }

    public WorkDetailVO getWorkDetail(String workUrl, String title, String type,
                                      SearchContext context) {
        if (isBangumiSubject(workUrl)) {
            return getBangumiDetail(workUrl, context);
        }
        // 先读详情缓存：同一作品在短时间内重复打开时不必再次请求源站。
        WorkDetailVO cached = readCachedDetail(workUrl, context);
        if (cached != null) {
            return cached;
        }
        // 客户端可能只带标题、不带 URL：先用聚合结果补出主来源地址，再查一次缓存。
        WorkItem grouped = resolveGroupedWork(title, type, workUrl, context);
        if (grouped != null && StringUtils.isBlank(workUrl)) {
            workUrl = firstSourceUrl(grouped);
            cached = readCachedDetail(workUrl, context);
            if (cached != null) {
                return cached;
            }
        }
        String detailUrl = workUrl;
        WorkItem groupedWork = grouped;
        WorkDetailVO detail = detailCache.getOrLoadDetail(detailUrl, context,
                () -> loadScriptDetail(detailUrl, groupedWork, context));
        if (detail != null) {
            refreshMissingAnimeMeta(detail, context);
            return detail;
        }
        // 番剧详情抓不到时，用 Bangumi 元数据兜底返回作品信息，避免用户只看到“暂不支持”。
        if (SearchTypeEnum.ANIME.getValue().equals(type) && animeMetadataService != null
                && StringUtils.isNotBlank(title)) {
            AnimeMetaVO meta = animeMetadataService.getByTitle(title);
            if (meta != null && meta.getBangumiId() != null) {
                List<WorkSource> sources = groupedWork == null || groupedWork.getSources() == null
                        ? List.of() : groupedWork.getSources();
                return bangumiDetail(meta, bangumiUrl(meta.getBangumiId()), sources);
            }
        }
        throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "暂不支持该作品站点或详情为空");
    }

    /**
     * 读取详情缓存；命中时补齐缺失的番剧元数据后返回。
     */
    private WorkDetailVO readCachedDetail(String workUrl, SearchContext context) {
        WorkDetailVO cached = detailCache.getDetail(workUrl, context);
        if (cached != null) {
            refreshMissingAnimeMeta(cached, context);
        }
        return cached;
    }

    /**
     * 回源加载详情。
     *
     * 没有匹配的脚本或脚本未返回详情时返回 null，交由调用方决定是否用 Bangumi 元数据兜底；
     * 需要人机验证时直接抛业务异常，不把验证页当成“找不到作品”。
     */
    private WorkDetailVO loadScriptDetail(String workUrl, WorkItem grouped, SearchContext context) {
        URI uri = checkUrl(workUrl);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        // 按脚本声明的 allowedHosts 匹配：不能把详情 URL 交给没有声明该域名的脚本，
        // 否则既绕不过出网白名单，也容易拿到错误站点的结构。
        for (ScriptDefinition definition : scriptRegistry.getDefinitions()) {
            if (!WORK_TYPES.contains(definition.meta().getSearchType()) || !definition.declaresDetail()) {
                continue;
            }
            List<String> declaredHosts = definition.meta().getAllowedHosts();
            if (!NetUtils.hostAllowed(host, declaredHosts)) {
                continue;
            }
            CaptchaChallengeCollector challenges = new CaptchaChallengeCollector();
            try {
                Map<String, Object> result = scriptRegistry.invokeDetail(
                        definition.meta().getName(), uri.toString(), withChallenges(context, challenges));
                WorkDetailVO detail = toDetailVO(result, uri, definition);
                if (detail != null) {
                    if (grouped != null && grouped.getSources() != null) {
                        detail.getSummary().setSources(grouped.getSources());
                    }
                    enrichAnimeMeta(detail);
                    return detail;
                }
            } catch (ScriptNoDetailException e) {
                log.debug("work script has no detail, script={}", definition.meta().getName());
            } catch (ScriptExecutionException e) {
                // 详情/播放页被验证组件挡住时，不能退化成“暂不支持该作品站点”：
                // 前端需要拿到明确的验证信号，才能把浏览器窗口交给用户。
                if (requiresVerification(challenges, e.getMessage())) {
                    log.info("work detail needs verification, script={}, url={}",
                            definition.meta().getName(), NetUtils.maskUrl(uri.toString()));
                    throw new BusinessException(ErrorCode.VERIFICATION_REQUIRED,
                            "该来源需要人机验证，完成验证后再试");
                }
                log.warn("work detail failed, script={}, url={}, reason={}",
                        definition.meta().getName(), NetUtils.maskUrl(uri.toString()), e.getMessage());
            }
        }
        return null;
    }

    private String bangumiUrl(long subjectId) {
        return "https://bgm.tv/subject/" + subjectId;
    }

    private WorkDetailVO getBangumiDetail(String workUrl, SearchContext context) {
        WorkDetailVO cached = detailCache.getDetail(workUrl, context);
        if (cached != null) {
            if (cached.getSummary() != null
                    && workUrl.equals(cached.getSummary().getDetailUrl())) {
                return cached;
            }
            // 缓存内容与请求地址不一致时丢弃，避免把错误详情反复返回给前端
            detailCache.evictDetail(workUrl, context);
        }
        return detailCache.getOrLoadDetail(workUrl, context, () -> loadBangumiDetail(workUrl));
    }

    private WorkDetailVO loadBangumiDetail(String workUrl) {
        long subjectId = bangumiSubjectId(workUrl);
        AnimeMetaVO meta = animeMetadataService == null ? null
                : animeMetadataService.getBySubjectId(subjectId);
        if (meta == null) {
            // 直连 Bangumi 时元数据失败通常不是条目不存在，而是网络、代理或镜像不可用；
            // 若直接报“不存在”，用户会误以为作品下架。
            throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                    "没有获取到 Bangumi 番剧信息。请检查网络、代理或镜像设置后重试。");
        }
        return bangumiDetail(meta, workUrl, List.of());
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
        if (StringUtils.isBlank(workUrl)) {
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
        if (detail.getAnimeMeta() != null) {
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
        if (StringUtils.isNotBlank(meta.getCoverUrl())) {
            detail.getSummary().setCoverUrl(meta.getCoverUrl());
        }
        if (StringUtils.isNotBlank(meta.getSummary())) {
            detail.getSummary().setDescription(meta.getSummary());
        }
        String title = firstNonBlank(meta.getNameCn(), meta.getName());
        if (StringUtils.isNotBlank(title)) {
            detail.getSummary().setTitle(title);
        }
        if (StringUtils.isNotBlank(meta.getName())) {
            detail.getSummary().setOriginalTitle(meta.getName());
        }
    }

    /**
     * 逐个发现并探测播放源。每完成一个来源立即回调一次，调用方负责流式返回给前端。
     */
    public void streamSources(String title, String type, SearchContext context,
                              Consumer<WorkSourceStreamVO> consumer) {
        streamSources(title, type, null, context, consumer);
    }

    /**
     * 带详情地址的播放源探测。
     *
     * 先直接探测用户当前打开作品的来源，再按标题补充其他来源。只按标题搜索时，
     * 站点排序会把目标作品排到第一页之后（例如 CamStreams 的编号作品），
     * 结果弹窗里一个来源都没有；详情地址来自用户已经打开的页面，可以直接作为
     * 该来源的锚点，不依赖搜索排名。
     */
    public void streamSources(String title, String type, String detailUrl,
                              SearchContext context,
                              Consumer<WorkSourceStreamVO> consumer) {
        WorkSource primary = buildDetailSource(detailUrl, title, type);
        if (primary != null) {
            consumer.accept(sourceEvent("DISCOVERED", primary, null, 0, null,
                    List.of(), List.of()));
            consumer.accept(probeSource(primary, type, context));
        }
        WorkItem grouped = resolveGroupedWork(title, type, detailUrl, context);
        if (grouped == null || grouped.getSources() == null || grouped.getSources().isEmpty()) {
            return;
        }
        // 当前来源已经直接探测过，按脚本去重，避免同一个来源在弹窗里被标题搜索结果覆盖。
        List<WorkSource> alternatives = grouped.getSources().stream()
                .filter(source -> !sameScript(source, primary))
                .toList();
        for (WorkSource source : alternatives) {
            consumer.accept(sourceEvent("DISCOVERED", source, null, 0, null,
                    List.of(), List.of()));
        }
        for (WorkSource source : alternatives) {
            consumer.accept(probeSource(source, type, context));
        }
    }

    /**
     * 把用户当前页面的地址还原成一个可直接探测的来源。
     *
     * 只有地址域名命中某个脚本的 allowedHosts 时才认为它属于该脚本；
     * Bangumi 等非脚本页面返回 null，退回按标题搜索。
     */
    private WorkSource buildDetailSource(String detailUrl, String title, String type) {
        if (StringUtils.isAnyBlank(detailUrl, type)) {
            return null;
        }
        String host = hostOf(detailUrl);
        if (host == null) {
            return null;
        }
        for (ScriptDefinition definition : scriptRegistry.getDefinitions()) {
            if (!type.equals(definition.meta().getSearchType()) || !NetUtils.hostAllowed(host, definition.meta().getAllowedHosts())) {
                continue;
            }
            String sourceName = StringUtils.isBlank(definition.meta().getDisplayName())
                    ? definition.meta().getName() : definition.meta().getDisplayName();
            return WorkSource.builder()
                    .sourceName(sourceName)
                    .scriptName(definition.meta().getName())
                    .sourceUrl(detailUrl)
                    .detailUrl(detailUrl)
                    .title(title)
                    .build();
        }
        return null;
    }

    private boolean sameScript(WorkSource source, WorkSource primary) {
        if (source == null || primary == null) {
            return false;
        }
        if (source.getScriptName() != null && primary.getScriptName() != null) {
            return source.getScriptName().equals(primary.getScriptName());
        }
        return source.getDetailUrl() != null
                && source.getDetailUrl().equals(primary.getDetailUrl());
    }

    private WorkSourceStreamVO probeSource(WorkSource source, String type, SearchContext context) {
        // 探测单个来源是否可播放：优先复用详情缓存，没有可播放地址时再调 detail，
        // 最后对播放地址发一次轻量 HTTP 探测，200/206 才认为真的可用。
        long started = System.currentTimeMillis();
        ScriptDefinition definition = findDefinition(source, type, context);
        if (definition == null) {
            return sourceEvent("FAILED", source, false, 0, "未找到对应脚本", List.of(), List.of());
        }
        CaptchaChallengeCollector challenges = new CaptchaChallengeCollector();
        SearchContext scriptContext = withChallenges(context, challenges);
        try {
            List<WorkUnit> units = List.of();
            List<WorkResource> resources = List.of();
            String probeUrl = null;
            WorkDetailVO cached = detailCache.getDetail(source.getDetailUrl(), context);
            if (cached != null) {
                units = cached.getUnits() == null ? List.of() : cached.getUnits();
                resources = cached.getResources() == null ? List.of() : cached.getResources();
                probeUrl = firstPlayableUrl(cached);
            }
            if (probeUrl == null) {
                // 缓存可能只有条目、没有可播放地址（旧缓存或部分解析），这时重新调 detail。
                Map<String, Object> detail = scriptRegistry.invokeDetail(
                        definition.meta().getName(), source.getDetailUrl(), scriptContext);
                units = toUnits(detail.get("units"));
                resources = toResources(detail.get("resources"));
                probeUrl = firstPlayableUrl(detail);
            }
            if (probeUrl == null) {
                evictIfInvalid(source, context);
                if (requiresVerification(challenges, null)) {
                    notifyVerification(definition.meta().getName());
                    return verificationEvent(source, definition, started, challenges);
                }
                notifyPlaybackFailure(definition.meta().getName(), ScriptFailureKind.PARSE,
                        "详情已返回，但没有解析到可播放地址");
                return sourceEvent("FAILED", source, false,
                        System.currentTimeMillis() - started, "未解析到剧集地址", units, resources);
            }
            // 只发探测请求，不下载媒体内容；200/206 说明地址当前可用。
            int status = probeHttp(probeUrl, definition, probeReferer(source, probeUrl));
            boolean available = status == 200 || status == 206;
            if (available) {
                notifyPlaybackSuccess(definition.meta().getName());
            } else {
                evictIfInvalid(source, context);
                notifyPlaybackFailure(definition.meta().getName(), kindOfStatus(status),
                        "播放地址不可用：HTTP " + status);
            }
            return sourceEvent(available ? "READY" : "FAILED", source, available,
                    System.currentTimeMillis() - started,
                    available ? "可用" : "HTTP " + status, units, resources);
        } catch (Exception e) {
            evictIfInvalid(source, context);
            if (requiresVerification(challenges, e.getMessage())) {
                log.info("source probe needs verification, source={}, detailUrl={}",
                        source.getSourceName(), NetUtils.maskUrl(source.getDetailUrl()));
                notifyVerification(definition.meta().getName());
                return verificationEvent(source, definition, started, challenges);
            }
            // detail 调用失败已经由注册中心记为 DETAIL，避免同一异常在播放阶段重复计数
            if (!(e instanceof ScriptExecutionException)) {
                notifyPlaybackFailure(definition.meta().getName(), ScriptFailureKind.UNKNOWN,
                        "播放探测失败：" + e.getMessage());
            }
            log.warn("source probe failed, source={}, detailUrl={}, reason={}",
                    source.getSourceName(), source.getDetailUrl(),
                    e.getClass().getSimpleName() + ": " + e.getMessage());
            return sourceEvent("FAILED", source, false,
                    System.currentTimeMillis() - started, "探测失败", List.of(), List.of());
        }
    }

    /**
     * 播放探测失败分类：只有明确的 HTTP 状态才归到站点/权限/限流，其余交给网络或未知。
     */
    private ScriptFailureKind kindOfStatus(int status) {
        if (status == 429) {
            return ScriptFailureKind.RATE_LIMIT;
        }
        if (status == 401 || status == 403) {
            return ScriptFailureKind.AUTH;
        }
        if (status <= 0) {
            return ScriptFailureKind.NETWORK;
        }
        return ScriptFailureKind.SITE;
    }

    private void notifyPlaybackSuccess(String scriptName) {
        if (healthMonitor == null || StringUtils.isBlank(scriptName)) {
            return;
        }
        try {
            healthMonitor.onSuccess(scriptName, ScriptStage.PLAYBACK);
        } catch (RuntimeException e) {
            log.warn("记录播放解析成功状态失败, script={}, reason={}", scriptName, e.getMessage());
        }
    }

    private void notifyPlaybackFailure(String scriptName, ScriptFailureKind kind, String reason) {
        if (healthMonitor == null || StringUtils.isBlank(scriptName)) {
            return;
        }
        try {
            healthMonitor.onPlaybackUnavailable(scriptName, kind, reason);
        } catch (RuntimeException e) {
            log.warn("记录播放解析失败状态失败, script={}, reason={}", scriptName, e.getMessage());
        }
    }

    private void notifyVerification(String scriptName) {
        if (healthMonitor == null || StringUtils.isBlank(scriptName)) {
            return;
        }
        try {
            healthMonitor.onVerification(scriptName);
        } catch (RuntimeException e) {
            log.warn("记录人机验证状态失败, script={}, reason={}", scriptName, e.getMessage());
        }
    }

    /**
     * 把当前请求的上下文复制一份并挂上本次探测专用的验证码收集器。
     * 每次探测单独收集，避免上一个来源的验证记录污染当前结果。
     */
    private SearchContext withChallenges(SearchContext context, CaptchaChallengeCollector challenges) {
        return SearchContext.withChallenges(challenges);
    }

    /**
     * 判断本次失败是否由人机验证导致。
     *
     * 优先使用脚本层收集到的挑战；脚本 HTTP 客户端抛出“需要人工验证”时也能兜底，
     * 这样没有挑战收集器的上下文同样能标记出来。
     */
    private boolean requiresVerification(CaptchaChallengeCollector challenges, String message) {
        if (challenges != null && !challenges.snapshot().isEmpty()) {
            return true;
        }
        return message != null && message.contains("需要人工验证");
    }

    private WorkSourceStreamVO verificationEvent(WorkSource source, ScriptDefinition definition,
                                                 long started,
                                                 CaptchaChallengeCollector challenges) {
        List<CaptchaChallengeVO> found = challenges == null ? List.of() : challenges.snapshot();
        String url = source.getDetailUrl();
        if (!found.isEmpty() && StringUtils.isNotBlank(found.get(0).url())) {
            url = found.get(0).url();
        }
        return WorkSourceStreamVO.builder()
                .stage("FAILED")
                .sourceName(source.getSourceName() == null ? "未知来源" : source.getSourceName())
                .scriptName(source.getScriptName())
                .sourceUrl(source.getSourceUrl())
                .detailUrl(source.getDetailUrl())
                .workTitle(source.getTitle())
                .available(false)
                .latencyMs(System.currentTimeMillis() - started)
                .message("该来源需要人机验证，完成验证后可重新探测")
                .units(List.of())
                .resources(List.of())
                .requiresVerification(true)
                .verificationUrl(url)
                .verificationSource(definition.meta().getName())
                .build();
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
                .workTitle(source.getTitle())
                .available(available)
                .latencyMs(latencyMs)
                .message(message)
                .units(units)
                .resources(resources)
                .build();
    }

    private ScriptDefinition findDefinition(WorkSource source, String type, SearchContext context) {
        String host = hostOf(source.getDetailUrl());
        for (ScriptDefinition definition : scriptRegistry.getDefinitions()) {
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
        detailCache.evictDetail(source.getDetailUrl(), context);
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

    /**
     * 探测播放地址是否可达。
     *
     * 很多站点的直链会先 302 到 CDN（例如 KVS 的 get_file → mediaN 域名），
     * 只要跳转目标仍在脚本白名单内且是公网地址就可以继续，不能把 3xx 直接当失败。
     * 重定向逐跳校验，避免借探测把请求打到内网或未授权站点。
     */
    private int probeHttp(String url, ScriptDefinition definition, String referer) throws Exception {
        URI current = URI.create(url);
        if (!probeTargetAllowed(current, definition)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "探测地址不合法或不在脚本白名单内");
        }
        EgressTransport transport = probeTransport();
        RedirectRunner.Outcome<Void> outcome = RedirectRunner.follow(
                current, RedirectPolicy.of(MAX_PROBE_REDIRECTS),
                // 每一跳都回到同一个校验；只校验首跳会让重定向成为绕过白名单的手段
                next -> {
                    if (!probeTargetAllowed(next, definition)) {
                        log.warn("probe redirect rejected, from={}, to={}",
                                NetUtils.maskUrl(current.toString()), NetUtils.maskUrl(next.toString()));
                        throw new BusinessException(ErrorCode.PARAMS_ERROR, "播放地址跳转到了白名单外的站点");
                    }
                    return next;
                },
                (uri, hop, previousStatus) -> {
                    // 只取状态和 Location：请求带 Range，响应体拿到后立刻关闭，
                    // 不下载整段视频。
                    try (EgressResponse response = transport.send(probeRequest(uri, referer))) {
                        String location = response.header("location");
                        return new RedirectRunner.Response<>(response.status(),
                                location.isBlank() ? null : location, null);
                    }
                });
        // 跳转次数超限时保留最后一次 3xx，让上层按不可用处理，而不是误判成功
        return outcome.response().status();
    }

    /** 探测用传输层；单独抽出来方便组件测试替换成直连客户端。 */
    EgressTransport probeTransport() {
        EgressTransport current = probeTransportCache;
        if (current != null) {
            return current;
        }
        current = OkHttpEgressTransport.forRequests(PROBE_TIMEOUT_MILLIS,
                scriptProperties.getProxyMode(),
                scriptProperties.getProxyHost(),
                scriptProperties.getProxyPort(),
                ScriptLimits.PROXY_BYPASS_HOSTS);
        probeTransportCache = current;
        return current;
    }

    private EgressRequest probeRequest(URI uri, String referer) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Range", "bytes=0-0");
        // 与视频代理使用同一套浏览器 UA，避免站点对探测 UA 返回 403。
        headers.put("User-Agent", SafeHttpClientFactory.BROWSER_USER_AGENT);
        if (StringUtils.isNotBlank(referer)) {
            headers.put("Referer", referer);
        }
        return new EgressRequest("GET", uri, headers, null);
    }

    /** 探测目标必须同时满足协议、脚本白名单和公网地址三项。 */
    boolean probeTargetAllowed(URI uri, ScriptDefinition definition) {
        if (uri == null || definition == null || definition.meta() == null) {
            return false;
        }
        try {
            UrlSafety.require(uri, probePolicy(definition));
            return true;
        } catch (UrlRejectedException e) {
            return false;
        }
    }

    /**
     * 播放探测策略：只允许脚本自己声明的主机，且必须是公网地址。
     */
    private UrlPolicy probePolicy(ScriptDefinition definition) {
        return UrlPolicy.builder(UrlMessages.of("探测地址"))
                .hostRule(host -> NetUtils.hostAllowed(host, definition.meta().getAllowedHosts()))
                .build();
    }

    /** 探测时带的来源页：优先用条目详情页，缺失时退回播放地址自身站点根。 */
    private String probeReferer(WorkSource source, String probeUrl) {
        String detailUrl = source == null ? null : source.getDetailUrl();
        if (detailUrl != null && UrlNormalizer.isHttpUrl(detailUrl)) {
            return detailUrl;
        }
        try {
            URI uri = URI.create(probeUrl);
            return uri.getScheme() + "://" + uri.getAuthority() + "/";
        } catch (RuntimeException e) {
            return null;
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
        if (workGroupLookup == null || !WORK_TYPES.contains(type)) {
            return null;
        }
        return workGroupLookup.find(title, type, workUrl, context);
    }

    private String firstSourceUrl(WorkItem item) {
        if (item.getSources() != null) {
            for (WorkSource source : item.getSources()) {
                if (StringUtils.isNotBlank(source.getDetailUrl())) {
                    return source.getDetailUrl();
                }
            }
        }
        return item.getDetailUrl();
    }

    private URI checkUrl(String workUrl) {
        try {
            return UrlSafety.require(workUrl, workDetailPolicy());
        } catch (UrlRejectedException e) {
            // 作品地址的校验失败统一按参数错误返回
            throw new BusinessException(ErrorCode.PARAMS_ERROR, e.getMessage());
        }
    }

    /**
     * 作品详情出网策略：http/https + 全局或作品类脚本声明的主机。
     */
    private UrlPolicy workDetailPolicy() {
        return UrlPolicy.builder(UrlMessages.of("作品地址")
                        .withPrivateAddress("作品来源不能是内网地址")
                        .withHostNotAllowed("作品来源不在白名单内"))
                .hostRule(this::isHostAllowed)
                .build();
    }

    private boolean isHostAllowed(String host) {
        Set<String> allowed = new LinkedHashSet<>();
        for (String item : scriptProperties.getAllowedHosts()) {
            allowed.add(item.toLowerCase(Locale.ROOT));
        }
        for (ScriptDefinition definition : scriptRegistry.getDefinitions()) {
            if (!WORK_TYPES.contains(definition.meta().getSearchType())
                    || definition.meta().getAllowedHosts() == null) {
                continue;
            }
            for (String item : definition.meta().getAllowedHosts()) {
                if (StringUtils.isNotBlank(item)) {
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
        if (StringUtils.isBlank(title)) {
            return null;
        }
        String sourceName = definition.meta().getDisplayName() == null
                || definition.meta().getDisplayName().isBlank()
                ? definition.meta().getName() : definition.meta().getDisplayName();
        String contentType = asString(item.get("contentType"));
        if (StringUtils.isBlank(contentType)) {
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
            if (StringUtils.isBlank(title)) {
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
            if (StringUtils.isNotBlank(value)) {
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
        if (StringUtils.isBlank(value)) {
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
            if (StringUtils.isNotBlank(tag)) {
                tags.add(tag);
            }
            if (tags.size() >= 10) {
                break;
            }
        }
        return tags;
    }
}
