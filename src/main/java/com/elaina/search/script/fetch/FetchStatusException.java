package com.elaina.search.script.fetch;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;

import lombok.Getter;

/**
 * 目标站点返回了非 2xx 状态。
 *
 * 普通抓取失败只需要一句“抓取失败”，但 AI 侦查需要区分限流（429/503）
 * 和权限问题（401/403），才能决定是停手还是换来源。状态码放在异常里，
 * 调用方不用解析字符串。
 *
 * @author elaina
 */
@Getter
public class FetchStatusException extends BusinessException {

    private static final long serialVersionUID = 1L;

    private final int status;

    public FetchStatusException(int status) {
        super(ErrorCode.OPERATION_ERROR, "抓取失败: HTTP " + status);
        this.status = status;
    }
}
