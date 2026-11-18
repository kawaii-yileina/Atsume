package com.elaina.search.common;
import com.elaina.search.exception.ThrowUtils;

import java.io.Serializable;

import lombok.Data;

/**
 * 通用分页请求
 *
 * @author elaina
 */
@Data
public class PageRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 分页上限常量，供各 Service 入口统一校验（配合 ThrowUtils 使用）
     */
    public static final long MAX_CURRENT = 10000L;
    public static final long MAX_PAGE_SIZE = 100L;
    public static final long DEFAULT_CURRENT = 1L;
    public static final long DEFAULT_PAGE_SIZE = 10L;

    private long current = DEFAULT_CURRENT;

    private long pageSize = DEFAULT_PAGE_SIZE;

    /**
     * 静默修正非法分页参数（仅纠正，不校验业务上限）
     */
    public void clamp() {
        if (current < 1) {
            current = DEFAULT_CURRENT;
        }
        if (pageSize < 1) {
            pageSize = DEFAULT_PAGE_SIZE;
        }
    }
}
