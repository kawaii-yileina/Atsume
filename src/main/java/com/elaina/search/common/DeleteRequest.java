package com.elaina.search.common;

import java.io.Serializable;

import lombok.Data;

/**
 * 通用删除请求
 *
 * @author elaina
 */
@Data
public class DeleteRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;
}
