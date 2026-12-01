package com.elaina.search.script.fetch;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;

/**
 * 抓取在传输层失败：超时、连接重置、DNS 解析失败等。
 *
 * 其他抓取失败（响应过大、类型不允许、域名越界）属于请求或配置问题，
 * 不能和网络故障混为一谈，否则探查会把"地址写错"误判成源站不可用。
 *
 * @author elaina
 */
public class FetchNetworkException extends BusinessException {

    private static final long serialVersionUID = 1L;

    public FetchNetworkException(String message, Throwable cause) {
        super(ErrorCode.OPERATION_ERROR, message);
        initCause(cause);
    }
}
