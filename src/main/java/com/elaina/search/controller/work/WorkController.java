package com.elaina.search.controller.work;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.animeVO.AnimeCharacterVO;
import com.elaina.search.model.vo.animeVO.AnimeCommentPageVO;
import com.elaina.search.model.vo.animeVO.AnimeMetaVO;
import com.elaina.search.model.vo.animeVO.DanmakuResultVO;
import com.elaina.search.model.vo.work.WorkDetailVO;
import com.elaina.search.model.vo.work.WorkSourceStreamVO;
import com.elaina.search.service.work.AnimeMetadataService;
import com.elaina.search.service.work.DanmakuService;
import com.elaina.search.service.work.WorkDetailService;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 小说、漫画、番剧、连续剧作品详情接口。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/work")
@Slf4j
public class WorkController {

    private final WorkDetailService workDetailService;

    private final DanmakuService danmakuService;

    private final AnimeMetadataService animeMetadataService;

    /** 源探测 SSE 专用线程池；容量有限，超限时直接返回 429。 */
    private final Executor sourceStreamExecutor;

    public WorkController(WorkDetailService workDetailService,
                          DanmakuService danmakuService,
                          AnimeMetadataService animeMetadataService,
                          @Qualifier("sourceStreamExecutor") Executor sourceStreamExecutor) {
        this.workDetailService = workDetailService;
        this.danmakuService = danmakuService;
        this.animeMetadataService = animeMetadataService;
        this.sourceStreamExecutor = sourceStreamExecutor;
    }

    @GetMapping("/detail")
    public BaseResponse<WorkDetailVO> getWorkDetail(@RequestParam("url") String url,
                                                    @RequestParam(value = "title", required = false) String title,
                                                    @RequestParam(value = "type", required = false) String type) {
        return ResultUtils.success(workDetailService.getWorkDetail(
                url, title, type, SearchContext.empty()));
    }

    @GetMapping("/anime/meta")
    public BaseResponse<AnimeMetaVO> animeMeta(@RequestParam("title") String title) {
        return ResultUtils.success(animeMetadataService.getByTitle(title));
    }

    /**
     * 吐槽分页。详情页切到「吐槽」后按 20 条一页滚动加载，不在详情接口里带全量评论。
     */
    @GetMapping("/anime/comments")
    public BaseResponse<AnimeCommentPageVO> animeComments(
            @RequestParam("subjectId") long subjectId,
            @RequestParam(value = "offset", defaultValue = "0") int offset,
            @RequestParam(value = "limit", defaultValue = "20") int limit) {
        return ResultUtils.success(animeMetadataService.getComments(subjectId, offset, limit));
    }

    /**
     * 作品角色表。角色数量少，一次返回；前端在「角色」页签展示。
     */
    @GetMapping("/anime/characters")
    public BaseResponse<List<AnimeCharacterVO>> animeCharacters(
            @RequestParam("subjectId") long subjectId) {
        return ResultUtils.success(animeMetadataService.getCharacters(subjectId));
    }

    @GetMapping(value = "/sources/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamSources(@RequestParam("title") String title,
                                    @RequestParam("type") String type,
                                    @RequestParam(value = "url", required = false) String detailUrl) {
        SseEmitter emitter = new SseEmitter(120_000L);
        AtomicBoolean closed = new AtomicBoolean(false);
        emitter.onCompletion(() -> closed.set(true));
        emitter.onTimeout(() -> {
            closed.set(true);
            emitter.complete();
        });
        emitter.onError(error -> closed.set(true));
        SearchContext context = SearchContext.empty();
        try {
            CompletableFuture.runAsync(() -> {
                try {
                    workDetailService.streamSources(title, type, detailUrl, context,
                            event -> sendSource(emitter, closed, event));
                    if (closed.compareAndSet(false, true)) {
                        emitter.complete();
                    }
                } catch (RuntimeException e) {
                    log.error("work source stream failed, title={}, type={}", title, type, e);
                    if (closed.compareAndSet(false, true)) {
                        emitter.completeWithError(e);
                    }
                }
            }, sourceStreamExecutor);
        } catch (RejectedExecutionException e) {
            // 并发探测已满：明确告诉前端稍后再试，而不是无限排队拖垮线程池。
            closed.set(true);
            throw new BusinessException(ErrorCode.TOO_MANY_REQUEST_ERROR,
                    "同时进行的播放源探测过多，请稍后再试");
        }
        return emitter;
    }

    @GetMapping("/danmaku")
    public BaseResponse<DanmakuResultVO> danmaku(
            @RequestParam("title") String title,
            @RequestParam("episode") int episode,
            @RequestParam(value = "bangumiId", required = false) Long bangumiId) {
        return ResultUtils.success(danmakuService.get(title, episode, bangumiId));
    }

    private void sendSource(SseEmitter emitter, AtomicBoolean closed, WorkSourceStreamVO event) {
        if (closed.get()) {
            return;
        }
        try {
            emitter.send(SseEmitter.event().name("source").data(event));
        } catch (IOException e) {
            closed.set(true);
            throw new UncheckedIOException(e);
        }
    }
}
