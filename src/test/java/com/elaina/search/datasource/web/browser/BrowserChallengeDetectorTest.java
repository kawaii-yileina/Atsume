package com.elaina.search.datasource.web.browser;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BrowserChallengeDetectorTest {

    @Test
    void detects_captcha_page() {
        assertTrue(BrowserChallengeDetector.isChallenge(
                "<html><head><title>安全验证</title></head><body>请输入验证码</body></html>"));
    }

    @Test
    void detects_robot_page() {
        assertTrue(BrowserChallengeDetector.isChallenge(
                "<html><body>Verify you are human. Unusual traffic detected.</body></html>"));
    }

    @Test
    void ignores_normal_page() {
        assertFalse(BrowserChallengeDetector.isChallenge(
                "<html><head><title>普通页面</title></head><body><h1>Java</h1></body></html>"));
    }

    @Test
    void ignores_search_result_that_mentions_captcha() {
        assertFalse(BrowserChallengeDetector.isChallenge("""
                <html><head><title>OpenAI - Google Search</title></head><body>
                <div id="search"><div id="rso">
                <div class="MjjYud"><h3>How to solve CAPTCHA</h3><p>CAPTCHA guide</p></div>
                <div class="MjjYud"><h3>OpenAI</h3><p>OpenAI official site</p></div>
                <div class="MjjYud"><h3>AI news</h3><p>Latest AI news</p></div>
                </div></div></body></html>
                """));
    }
}
