package com.elaina.search.script.image;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * NX-002 的回归约定：referer 参数不能把任意站点的 Cookie 带去任意图片主机。
 */
class ImageCredentialResolverTest {

    @Test
    void 显式映射可以跨域使用图片站点凭据() {
        ImageCredentialResolver.Plan plan = ImageCredentialResolver.resolve(
                "i.pximg.net", null, "www.pixiv.net", true);

        assertNotNull(plan);
        assertEquals("www.pixiv.net", plan.credentialHost());
        assertTrue(plan.attachCredential());
    }

    @Test
    void 外部referer不能指定无关站点的凭据() {
        // 攻击请求：src 是攻击者主机，referer 却填了 www.pixiv.net
        ImageCredentialResolver.Plan plan = ImageCredentialResolver.resolve(
                "evil.example", "www.pixiv.net", null, true);

        assertNotNull(plan);
        assertEquals("evil.example", plan.credentialHost(), "应改用图片主机自己的凭据");
        assertEquals("www.pixiv.net", plan.refererHost(), "Referer 仍按请求发送");
    }

    @Test
    void 父域可以覆盖子域() {
        ImageCredentialResolver.Plan plan = ImageCredentialResolver.resolve(
                "i.pixiv.net", "pixiv.net", null, true);

        assertEquals("pixiv.net", plan.credentialHost());
        assertTrue(plan.attachCredential());
    }

    @Test
    void 后缀相似的主机不算父域() {
        ImageCredentialResolver.Plan plan = ImageCredentialResolver.resolve(
                "evilexample.com", "example.com", null, true);

        assertEquals("evilexample.com", plan.credentialHost());
    }

    @Test
    void http目标不允许附带凭据() {
        ImageCredentialResolver.Plan plan = ImageCredentialResolver.resolve(
                "i.pximg.net", "www.pixiv.net", "www.pixiv.net", false);

        assertFalse(plan.attachCredential());
    }

    @Test
    void 非法图片主机返回空() {
        assertNull(ImageCredentialResolver.resolve(" ", null, null, true));
        assertNull(ImageCredentialResolver.resolve("https://evil.example/x", null, null, true));
    }
}
