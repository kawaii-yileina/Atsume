package com.elaina.search.controller.work;

import java.util.List;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.vo.danmaku.DanmakuAnimeVO;
import com.elaina.search.model.vo.danmaku.DanmakuEpisodeVO;
import com.elaina.search.model.vo.danmaku.DanmakuMatchVO;
import com.elaina.search.model.vo.danmaku.DanmakuSourceVO;
import com.elaina.search.model.vo.animeVO.DanmakuCommentVO;
import com.elaina.search.service.work.danmaku.DanmakuFacade;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 播放器弹幕接口。
 *
 * 只做读取和源选择；发送弹幕不在当前范围，因此没有写接口。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/work/danmaku")
@RequiredArgsConstructor
public class DanmakuController {

    private final DanmakuFacade danmakuFacade;

    @GetMapping("/sources")
    public BaseResponse<List<DanmakuSourceVO>> sources() {
        return ResultUtils.success(danmakuFacade.sources());
    }

    /**
     * 按标题搜索弹幕源，供手动换源使用。
     */
    @GetMapping("/search")
    public BaseResponse<List<DanmakuAnimeVO>> search(
            @RequestParam("source") String source,
            @RequestParam("keyword") String keyword) {
        return ResultUtils.success(danmakuFacade.search(source, keyword));
    }

    /**
     * 自动匹配当前番剧和集数。
     */
    @GetMapping("/match")
    public BaseResponse<DanmakuMatchVO> match(
            @RequestParam("source") String source,
            @RequestParam(value = "bangumiId", required = false) Long bangumiId,
            @RequestParam(value = "animeId", required = false) String animeId,
            @RequestParam(value = "title", required = false) String title,
            @RequestParam(value = "airDate", required = false) String airDate,
            @RequestParam("episode") int episode) {
        if (animeId != null && !animeId.isBlank()) {
            return ResultUtils.success(danmakuFacade.matchBySeason(
                    source, animeId, episode));
        }
        return ResultUtils.success(danmakuFacade.match(
                source, bangumiId, title, airDate, episode));
    }

    /**
     * 按番剧 id 读取分集：B 站是 season_id，弹弹play 是 animeId。
     */
    @GetMapping("/episodes")
    public BaseResponse<List<DanmakuEpisodeVO>> episodes(
            @RequestParam("source") String source,
            @RequestParam("animeId") String animeId) {
        return ResultUtils.success(danmakuFacade.episodes(source, animeId));
    }

    /**
     * 按分集 id 读取弹幕：B 站是 cid，弹弹play 是 episodeId。
     */
    @GetMapping("/comments")
    public BaseResponse<List<DanmakuCommentVO>> comments(
            @RequestParam("source") String source,
            @RequestParam("episodeId") String episodeId) {
        return ResultUtils.success(danmakuFacade.comments(source, episodeId));
    }
}
