package com.elaina.search.model.vo.captcha;

/**
 * 人工验证会话状态。
 *
 * @param id           会话 id
 * @param source       脚本源
 * @param url          验证页面
 * @param imageDataUrl 验证码截图 data URL
 * @param status       PENDING / VERIFIED / EXPIRED
 * @param message      提示信息
 * @author elaina
 */
public record CaptchaSessionVO(String id, String source, String url, String imageDataUrl,
                               String status, String message) {
}
