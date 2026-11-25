package com.elaina.search.service.work.danmaku;

import java.util.ArrayList;
import java.util.List;

import com.elaina.search.config.search.AnimeProperties;
import com.elaina.search.model.vo.danmaku.DanmakuAnimeVO;
import com.elaina.search.model.vo.danmaku.DanmakuEpisodeVO;
import com.elaina.search.model.vo.danmaku.DanmakuMatchVO;
import com.elaina.search.model.vo.danmaku.DanmakuSourceVO;
import com.elaina.search.model.vo.animeVO.DanmakuCommentVO;
import com.elaina.search.service.work.DanmakuService;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 弹幕源统一入口。
 *
 * 控制器只认识 source 字符串，具体是 B 站还是弹弹play 由这里分派；
 * 以后增加第三个源时不用改接口。
 *
 * @author elaina
 */
@Service
@RequiredArgsConstructor
public class DanmakuFacade {

    private final AnimeProperties properties;

    private final BilibiliDanmakuService bilibiliService;

    private final DanmakuService dandanService;

    public List<DanmakuSourceVO> sources() {
        List<DanmakuSourceVO> sources = new ArrayList<>();
        sources.add(DanmakuSourceVO.builder()
                .id("bilibili")
                .name("B站")
                .enabled(properties.isBilibiliDanmakuEnabled()
                        && bilibiliService.enabled())
                .message(properties.isBilibiliDanmakuEnabled()
                        ? "" : "服务端已关闭 B 站弹幕")
                .build());
        boolean dandanEnabled = dandanService.enabled();
        sources.add(DanmakuSourceVO.builder()
                .id("dandan")
                .name("弹弹play")
                .enabled(dandanEnabled)
                .message(dandanEnabled ? ""
                        : "服务端未配置弹弹play AppId/AppKey")
                .build());
        return sources;
    }

    public List<DanmakuAnimeVO> search(String source, String keyword) {
        if ("bilibili".equals(source)) {
            return bilibiliService.search(keyword);
        }
        if ("dandan".equals(source)) {
            return dandanService.search(keyword);
        }
        return List.of();
    }

    public DanmakuMatchVO match(String source, Long bangumiId, String title,
                                String airDate, int episode) {
        if ("bilibili".equals(source)) {
            return bilibiliService.match(bangumiId, title, airDate, episode);
        }
        if ("dandan".equals(source)) {
            return dandanService.match(title, episode, bangumiId);
        }
        return DanmakuMatchVO.builder()
                .source(source)
                .episodes(List.of())
                .matchedEpisodeIndex(-1)
                .message("不支持的弹幕源")
                .build();
    }

    public DanmakuMatchVO matchBySeason(String source, String animeId,
                                        int episode) {
        if ("bilibili".equals(source)) {
            return bilibiliService.matchBySeason(animeId, episode);
        }
        if ("dandan".equals(source)) {
            List<DanmakuEpisodeVO> episodes = dandanService.episodes(animeId);
            int matched = episode > 0 && episode <= episodes.size()
                    ? episode - 1 : -1;
            return DanmakuMatchVO.builder()
                    .source("dandan")
                    .episodes(episodes)
                    .matchedEpisodeIndex(matched)
                    .message(matched < 0 ? "没有对应这一集。" : "")
                    .build();
        }
        return DanmakuMatchVO.builder()
                .source(source)
                .episodes(List.of())
                .matchedEpisodeIndex(-1)
                .message("不支持的弹幕源")
                .build();
    }

    public List<DanmakuEpisodeVO> episodes(String source, String animeId) {
        if ("bilibili".equals(source)) {
            return bilibiliService.matchBySeason(animeId, 1).getEpisodes();
        }
        if ("dandan".equals(source)) {
            return dandanService.episodes(animeId);
        }
        return List.of();
    }

    public List<DanmakuCommentVO> comments(String source, String episodeId) {
        if ("bilibili".equals(source)) {
            return bilibiliService.comments(episodeId);
        }
        if ("dandan".equals(source)) {
            return dandanService.commentsByEpisodeId(episodeId);
        }
        return List.of();
    }
}
