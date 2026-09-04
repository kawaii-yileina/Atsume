package com.elaina.search.datasource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.entity.Picture;
import com.elaina.search.config.CrawlerProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Component;

/**
 * 图片数据源（适配器模式 + 实时爬虫）
 * <p>图片无落库需求：实时爬取必应图片搜索结果。分页参数映射为必应 first 偏移量。</p>
 *
 * <p>合规约束（编码要求 §6.2 SSRF/爬虫红线）：仅访问固定域名 cn.bing.com，
 * 关键词只允许作为 URL query 参数传入（URL 编码由 Jsoup 处理），禁跟随任意重定向。</p>
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class PictureDataSource implements TypedDataSource<Picture> {

    private static final String BING_IMAGE_URL = "https://cn.bing.com/images/search";

    private final CrawlerProperties crawlerProperties;

    @Override
    public String getType() {
        return "picture";
    }

    @Override
    public IPage<Picture> doSearch(String searchText, long pageNum, long pageSize) {
        // 必应图片分页参数：first = (页码-1)*每页数 + 1
        long first = (pageNum - 1) * pageSize + 1;
        Document doc;
        try {
            doc = Jsoup.connect(BING_IMAGE_URL)
                    .data("q", searchText)
                    .data("first", String.valueOf(first))
                    // SSRF/合规防护：固定域名 + 超时 + 响应体限长 + 禁自动重定向
                    .timeout(crawlerProperties.getTimeoutMillis())
                    .maxBodySize(crawlerProperties.getMaxBodySize())
                    .userAgent(crawlerProperties.getUserAgent())
                    .followRedirects(false)
                    .get();
        } catch (IOException e) {
            log.warn("bing picture crawl failed, keyword length={}", searchText.length(), e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "图片数据获取异常");
        }

        Elements cards = doc.select(".iuscp.isv");
        List<Picture> pictures = new ArrayList<>();
        for (Element card : cards) {
            // 必应将原图地址与标题放在 .iusc 的 m 属性（json 串）中
            Element meta = card.selectFirst(".iusc");
            if (meta == null) {
                continue;
            }
            String metaJson = meta.attr("m");
            String murl = JSONUtil.parseObj(metaJson).getStr("murl");
            Element titleNode = card.selectFirst(".inflnk");
            if (murl == null || murl.isBlank()) {
                continue;
            }
            String title = titleNode == null ? "" : titleNode.attr("aria-label");
            pictures.add(new Picture(title, murl));
            if (pictures.size() >= pageSize) {
                break;
            }
        }
        Page<Picture> page = new Page<>(pageNum, pageSize);
        page.setRecords(pictures);
        return page;
    }
}
