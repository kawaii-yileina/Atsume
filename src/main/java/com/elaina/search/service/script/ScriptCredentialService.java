package com.elaina.search.service.script;

import java.util.List;

/**
 * 用户数据源凭据服务（A4.1 §9.8）：按 host 存取加密凭据
 *
 * @author elaina
 */
public interface ScriptCredentialService {

    /**
     * 保存（或覆盖）用户在某 host 的凭据（明文入参，加密落库）
     */
    void saveCredential(long userId, String host, String scriptName, String plainCredential);

    /**
     * 读取用户在指定 host 的明文凭据；不存在返回 null
     */
    String getCredential(long userId, String host);

    /**
     * 删除用户在指定 host 的凭据
     */
    boolean deleteCredential(long userId, String host);

    /**
     * 列出用户已配置凭据的 host 清单（不返回密文/明文）
     */
    List<String> listHosts(long userId);
}
