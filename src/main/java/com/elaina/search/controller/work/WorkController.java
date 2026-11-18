package com.elaina.search.controller.work;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import com.elaina.search.annotation.RateLimit;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.model.vo.work.WorkDetailVO;
import com.elaina.search.model.vo.work.WorkSourceStreamVO;
import com.elaina.search.model.vo.animeVO.AnimeMetaVO;
import com.elaina.search.model.vo.animeVO.DanmakuResultVO;
import com.elaina.search.service.user.UserService;
import com.elaina.search.service.work.AnimeMetadataService;
import com.elaina.search.service.work.DanmakuService;
import com.elaina.search.service.work.WorkDetailService;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
@RequiredArgsConstructor
@Slf4j
public class WorkController {

    private final WorkDetailService workDetailService;

    private final DanmakuService danmakuService;

    private final AnimeMetadataService animeMetadataService;

    private final UserService userService;

    @RateLimit(action = "work-detail")
    @GetMapping("/detail")
    public BaseResponse<WorkDetailVO> getWorkDetail(@RequestParam("url") String url,
                                                    @RequestParam(value = "title", required = false) String title,
                                                    @RequestParam(value = "type", required = false) String type,
                                                    HttpServletRequest request) {
        return ResultUtils.success(workDetailService.getWorkDetail(
                url, title, type, searchContext(request)));
    }

    @RateLimit(action = "anime-meta", perSecond = 0.5)
    @GetMapping("/anime/meta")
    public BaseResponse<AnimeMetaVO> animeMeta(@RequestParam("title") String title,
                                               HttpServletRequest request) {
        return ResultUtils.success(animeMetadataService.getByTitle(title));
    }

    @RateLimit(action = "work-source-probe", perSecond = 0.5)
    @GetMapping(value = "/sources/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamSources(@RequestParam("title") String title,
                                    @RequestParam("type") String type,
                                    HttpServletRequest request) {
        SseEmitter emitter = new SseEmitter(120_000L);
        AtomicBoolean closed = new AtomicBoolean(false);
        emitter.onCompletion(() -> closed.set(true));
        emitter.onTimeout(() -> {
            closed.set(true);
            emitter.complete();
        });
        emitter.onError(error -> closed.set(true));
        SearchContext context = searchContext(request);
        CompletableFuture.runAsync(() -> {
            try {
                workDetailService.streamSources(title, type, context,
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
        });
        return emitter;
    }

    @RateLimit(action = "work-danmaku", perSecond = 0.5)
    @GetMapping("/danmaku")
    public BaseResponse<DanmakuResultVO> danmaku(
            @RequestParam("title") String title,
            @RequestParam("episode") int episode,
            @RequestParam(value = "bangumiId", required = false) Long bangumiId,
            HttpServletRequest request) {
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

    private SearchContext searchContext(HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUser(request);
        if (loginUser == null) {
            return SearchContext.anonymous();
        }
        boolean admin = UserRoleEnum.ADMIN.getValue().equals(loginUser.getUserRole());
        return SearchContext.of(loginUser.getId(), admin);
    }
}
