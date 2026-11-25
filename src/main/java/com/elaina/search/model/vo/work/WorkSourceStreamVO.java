package com.elaina.search.model.vo.work;

import java.io.Serializable;
import java.util.List;

import com.elaina.search.model.WorkResource;
import com.elaina.search.model.WorkUnit;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 详情页播放源流式探测事件。
 *
 * DISCOVERED 只带来源信息，READY/FAILED 表示该来源已完成解析与可用性探测。
 *
 * @author elaina
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkSourceStreamVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String stage;

    private String sourceName;

    private String scriptName;

    private String sourceUrl;

    private String detailUrl;

    /**
     * 该来源搜索到的作品名，供前端在选源时做译名二次确认。
     */
    private String workTitle;

    private Boolean available;

    private long latencyMs;

    private String message;

    private List<WorkUnit> units;

    private List<WorkResource> resources;

    /**
     * 该来源是否需要用户先完成人机验证。
     *
     * 命中时前端展示“需要验证”，用户点击后打开本机可见浏览器窗口，
     * 完成后重新探测；不要把这类来源当成普通的“检索失败”。
     */
    private Boolean requiresVerification;

    /**
     * 需要验证的页面地址；前端用它启动验证会话。
     */
    private String verificationUrl;

    /**
     * 需要验证的脚本名；人工验证完成后 Cookie 按这个脚本保存。
     */
    private String verificationSource;
}
