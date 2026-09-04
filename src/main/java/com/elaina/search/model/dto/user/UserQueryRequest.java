package com.elaina.search.model.dto.user;

import com.elaina.search.common.PageRequest;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serializable;

/**
 * 用户查询请求（普通用户按昵称模糊搜索；管理员可附加账号/角色条件）
 *
 * @author elaina
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class UserQueryRequest extends PageRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String userName;

    /**
     * 仅管理员可用：按账号精确查询
     */
    private String userAccount;

    /**
     * 仅管理员可用：按角色过滤
     */
    private String userRole;

    /**
     * true 时仅允许查询本人（配合权限体系）
     */
    private Boolean my;
}
