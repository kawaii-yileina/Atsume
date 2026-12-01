package com.elaina.search.config.search;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.elaina.search.config.search.limits.SearchLimits;

import lombok.Data;

/**
 * 搜索用户偏好（atsume.search.*）。
 *
 * 只保留会随用户习惯变化、需要持久化的开关；
 * 时延、结果条数、统计窗口等固定参数见 {@link SearchLimits}。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.search")
public class SearchProperties {

    /**
     * 是否记录本机搜索历史。
     */
    private boolean historyEnabled = true;
}
