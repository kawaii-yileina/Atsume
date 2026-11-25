package com.elaina.search.service.script;

import java.util.List;

/**
 * 站点登录凭据服务（A4.1 §9.8）：按 host 存取加密凭据。
 *
 * 桌面版单用户，凭据就是本机凭据。
 *
 * @author elaina
 */
public interface ScriptCredentialService {

    /**
     * 保存（或覆盖）某 host 的凭据（明文入参，加密落库）。
     */
    void saveCredential(String host, String scriptName, String plainCredential);

    /**
     * 读取指定 host 的明文凭据；不存在返回 null。
     */
    String getCredential(String host);

    /**
     * 删除指定 host 的凭据。
     */
    boolean deleteCredential(String host);

    /**
     * 列出已配置凭据的 host 清单（不返回密文/明文）。
     */
    List<String> listHosts();
}
