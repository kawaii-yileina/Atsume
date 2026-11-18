package com.elaina.search.datasource.media;
import com.elaina.search.datasource.SearchQuery;
import com.elaina.search.datasource.TypedDataSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import com.elaina.search.utils.text.JsonUtils;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.entity.content.Picture;
import com.elaina.search.config.search.CrawlerProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Component;

/**
 * 图片数据源（适配器模式 + 实时爬虫）
 * 图片无落库需求：实时爬取必应图片搜索结果。分页参数映射为必应 first 偏移量。
 *
 * 合规约束（编码要求 §6.2 SSRF/爬虫红线）：仅访问固定域名 cn.bing.com，
 * 关键词只允许作为 URL query 参数传入（URL 编码由 Jsoup 处理），禁跟随任意重定向。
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
    public IPage<Picture> doSearch(SearchQuery query) {
        String searchText = query.searchText();
        long pageNum = query.pageNum();
        long pageSize = query.pageSize();
        // 必应图片的翻页参数 first 表示“从第几条结果开始”，从 1 计数，
        // 所以第 pageNum 页的起点是 (pageNum-1)*pageSize + 1；这里没有加深度上限，
        // 分页上限由上层门面统一限制。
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
            String murl = JsonUtils.readTree(metaJson).path("murl").asText("");
            Element titleNode = card.selectFirst(".inflnk");
            if (murl == null || murl.isBlank()) {
                continue;
            }
            String title = titleNode == null ? "" : titleNode.attr("aria-label");
            pictures.add(new Picture(title, murl));
            if (pictures.size() >= (int) pageSize * 3) {
                break;
            }
        }
        // 相关性过滤：必应对长尾关键词/深翻页偶发返回完全无关的推广结果，
        // 保留标题或 URL 命中任一关键词分词的条目；全被过滤时降级返回原始结果（可用性优先）
        // 空结果回退的原因：过滤是启发式的，若把全部结果都判为不相关，返回空页对用户更糟，
        // 不如把必应原始结果交回去，让用户自行判断。过滤只在“确实筛出了东西”时生效。
        List<Picture> relevant = filterByRelevance(pictures, searchText);
        List<Picture> finalList = relevant.isEmpty() ? pictures : relevant;
        if (finalList.size() > (int) pageSize) {
            finalList = new ArrayList<>(finalList.subList(0, (int) pageSize));
        }
        Page<Picture> page = new Page<>(pageNum, pageSize);
        page.setRecords(finalList);
        // 渐进式总数：必应爬虫拿不到全量 total，与脚本源同一约定
        // （当前页之前的确切数 + 当前页 + 有余量时预支一页，供前端分页器翻页）
        boolean hasMore = (long) pictures.size() >= pageSize;
        page.setTotal((pageNum - 1) * pageSize + finalList.size() + (hasMore ? pageSize : 0));
        return page;
    }

    /**
     * 关键词相关性过滤：按空白/标点切分关键词取有效词根（长度 ≥ 2），
     * 标题或 URL 命中任一词根才算相关；无有效词根时跳过过滤
     */
    private List<Picture> filterByRelevance(List<Picture> pictures, String keyword) {
        // 拆分正则按空白和中英文常见标点切词：\s 空白，后面依次是中文逗号、句号、顿号、
        // 叹号、问号、中英文括号和方括号。切出来的词根只保留长度至少 2 的：
        // 单字（如“的”“图”）几乎命中一切结果，反而会放过无关条目。
        List<String> tokens = new ArrayList<>();
        for (String token : keyword.split("[\\s，。,、！!？?（）()\\[\\]]+")) {
            String trimmed = token.trim();
            if (trimmed.length() >= 2) {
                tokens.add(trimmed.toLowerCase());
            }
        }
        if (tokens.isEmpty()) {
            return pictures;
        }
        List<Picture> relevant = new ArrayList<>();
        for (Picture picture : pictures) {
            String haystack = (picture.getTitle() + " " + picture.getUrl()).toLowerCase();
            for (String token : tokens) {
                if (haystack.contains(token)) {
                    relevant.add(picture);
                    break;
                }
            }
        }
        return relevant;
    }
}
