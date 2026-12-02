package com.elaina.search.service.gallery;

import java.io.IOException;
import java.net.URI;
import java.util.Map;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptLimits;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.utils.http.NetUtils;
import com.elaina.search.utils.http.ResponseLimits;
import com.elaina.search.utils.http.egress.EgressRequest;
import com.elaina.search.utils.http.egress.EgressResponse;
import com.elaina.search.utils.http.egress.EgressTransport;
import com.elaina.search.utils.http.egress.OkHttpEgressTransport;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 图集详情出站请求器（A2.3）：只负责"发请求"，不解析内容
 * 与脚本沙箱共用同一出站代理配置（被墙站点一致）；不跟随重定向；
 * 响应体先限量再入内存，避免异常大响应打满堆。
 *
 * @author elaina
 */
@Component
@Slf4j
public class GalleryHttpFetcher {

    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";

    private final ScriptProperties scriptProperties;

    private final EgressTransport transport;

    public GalleryHttpFetcher(ScriptProperties scriptProperties) {
        this.scriptProperties = scriptProperties;
        this.transport = OkHttpEgressTransport.forRequests(
                ScriptLimits.HTTP_TIMEOUT_MILLIS,
                scriptProperties.getProxyMode(),
                scriptProperties.getProxyHost(),
                scriptProperties.getProxyPort(),
                ScriptLimits.PROXY_BYPASS_HOSTS);
    }

    /**
     * 抓取文本响应；非 200、超过体积上限或网络异常抛业务异常（由调用方决定是否兜底）
     */
    public String fetch(String url) {
        EgressRequest request = new EgressRequest("GET", URI.create(url),
                Map.of("Accept", "text/html,application/json", "User-Agent", USER_AGENT), null);
        try (EgressResponse response = transport.send(request)) {
            if (response.status() != 200) {
                log.warn("gallery fetch failed, status={}, url={}",
                        response.status(), NetUtils.maskUrl(url));
                throw new BusinessException(ErrorCode.SYSTEM_ERROR, "图集源暂时不可用");
            }
            return ResponseLimits.readText(response.body(), ScriptLimits.MAX_BODY_SIZE,
                    response.header("content-type"));
        } catch (ResponseLimits.ResponseTooLargeException e) {
            log.warn("gallery fetch exceeded limit, url={}, limit={}",
                    NetUtils.maskUrl(url), e.limitBytes());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "图集源响应过大");
        } catch (IOException e) {
            log.warn("gallery fetch failed, url={}, reason={}", NetUtils.maskUrl(url), e.getMessage());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "图集源暂时不可用");
        }
    }

    /**
     * 抓取文本响应；失败返回 null（供兜底策略静默降级，已记 DEBUG 日志）
     */
    public String fetchQuiet(String url) {
        try {
            return fetch(url);
        } catch (RuntimeException e) {
            log.debug("gallery fetch failed, url={}, reason={}", NetUtils.maskUrl(url), e.getMessage());
            return null;
        }
    }
}
