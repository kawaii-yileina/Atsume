package com.elaina.search.script.doctor.probe;

import java.util.Map;

import com.elaina.search.script.fetch.FetchResult;
import com.elaina.search.script.fetch.FetchStatusException;
import com.elaina.search.script.fetch.FetchStrategy;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 站点可达性复核：当沙箱证据里出现 429/503 时，用一次轻量根页面请求判断
 * 是整站不可用，还是只有某个接口被限流。
 *
 * 这个探测不走脚本、也不走熔断器：脚本可能因为一个可选接口失败就提前停手，
 * 导致证据里只有 503；直接用根页面复核，才能避免把脚本缺陷误判成源站故障。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class SourceReachabilityProbe {

    private final FetchStrategy fetchStrategy;

    /**
     * 站点根页面是否能正常访问。2xx/3xx 都算可达；网络失败、白名单拒绝或 4xx/5xx 返回 false。
     */
    public boolean isReachable(String host) {
        if (StringUtils.isBlank(host)) {
            return false;
        }
        String url = "https://" + host.trim() + "/";
        try {
            FetchResult result = fetchStrategy.fetch(url, Map.of(
                    "Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                    "Accept-Language", "zh-CN,zh;q=0.9"));
            return logStatus(host, result.status());
        } catch (FetchStatusException e) {
            return logStatus(host, e.getStatus());
        } catch (RuntimeException e) {
            // 复核结果决定失败归因（源站故障还是脚本缺陷），失败原因要能在生产日志里看到
            log.warn("source reachability probe failed, host={}, reason={}",
                    host, e.getMessage());
            return false;
        }
    }

    /**
     * 根页面 4xx/5xx 也要留下状态码：否则最终只会看到笼统的「源站不可用」，
     * 无法区分是整站故障、限流，还是复核时的偶发错误。
     */
    private boolean logStatus(String host, int status) {
        boolean reachable = isReachableStatus(status);
        if (!reachable) {
            log.warn("source reachability probe not reachable, host={}, status={}", host, status);
        }
        return reachable;
    }

    private boolean isReachableStatus(int status) {
        return status >= 200 && status < 400;
    }
}
