package com.elaina.search.utils.http.egress;

import java.io.IOException;

/**
 * 出网传输层。
 *
 * 存在的唯一目的：让“SSRF 校验时解析到的地址”和“真正连接用的地址”是同一次解析。
 * 项目里禁止再直接用 {@link java.net.http.HttpClient} 访问用户或脚本可控的地址，
 * 因为它会在校验之后再解析一次 DNS，给 DNS 重绑定留出窗口。
 *
 * @author elaina
 */
public interface EgressTransport {

    /**
     * 发送请求并返回未消费的响应体。
     *
     * 调用方必须关闭 {@link EgressResponse}（或用 try-with-resources），
     * 否则连接会一直占用到读超时。
     */
    EgressResponse send(EgressRequest request) throws IOException;
}
