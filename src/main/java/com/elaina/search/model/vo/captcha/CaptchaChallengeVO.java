package com.elaina.search.model.vo.captcha;

/**
 * 前端需要用户手动完成的验证码挑战。
 *
 * @param id          验证会话 id
 * @param source      来源脚本或站点
 * @param url         需要验证的页面
 * @param imageBase64 验证码截图 data URL
 * @param status      PENDING / VERIFIED / EXPIRED
 * @author elaina
 */
public record CaptchaChallengeVO(String id, String source, String url,
                                 String imageBase64, String status) {
}
