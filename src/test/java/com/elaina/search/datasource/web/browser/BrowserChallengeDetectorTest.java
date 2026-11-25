package com.elaina.search.datasource.web.browser;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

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
                <html><head><title>安全验证 - Google Search</title></head><body>
                <div id="search"><div id="rso">
                <div class="MjjYud"><h3>How to solve CAPTCHA</h3><p>请输入验证码：CAPTCHA guide</p></div>
                <div class="MjjYud"><h3>OpenAI</h3><p>OpenAI official site</p></div>
                <div class="MjjYud"><h3>AI news</h3><p>Latest AI news</p></div>
                </div></div></body></html>
                """));
    }

    @Test
    void ignores_normal_page_with_login_captcha_modal() {
        // AGE 动漫的登录弹窗带 form-captcha 输入框，整页仍是正常搜索结果页；
        // 这种页面不能当作人机验证，否则脚本永远拿不到数据。
        assertFalse(BrowserChallengeDetector.isChallenge("""
                <html><head><title>安全验证 - 葬送的芙莉莲 搜索结果 - AGE动漫</title></head><body>
                <header><nav><a href="/">首页</a><a href="/list">番剧列表</a><a href="/rank">排行榜</a></nav></header>
                <main>
                  <h6>关键词 葬送的芙莉莲 共找到 2 条记录</h6>
                  <a href="/detail/20260029">葬送的芙莉莲 第二季</a>
                  <a href="/detail/20230207">葬送的芙莉莲</a>
                  <p>更新至 10 集</p>
                </main>
                <div id="loginModal">
                  <form id="loginForm" action="#" method="post">
                    <p>请输入验证码</p>
                    <div class="g-recaptcha"></div>
                    <input type="text" name="form-username" />
                    <input type="text" name="form-captcha" id="form-captcha" />
                    <img id="captcha-Image" class="captcha-image" data-url="/v2/captcha" />
                  </form>
                </div>
                <footer><a href="/about">关于</a><a href="/contact">联系</a></footer>
                </body></html>
                """));
    }

    @Test
    void ignores_hidden_turnstile_login_modal() {
        // 很多站点在正常页面的隐藏登录弹窗里预置 Turnstile；隐藏节点不能算验证证据。
        assertFalse(BrowserChallengeDetector.isChallenge("""
                <html><head><title>示例站点</title></head><body>
                <div class="modal login-dialog" style="display:none">
                  <div class="cf-turnstile"></div>
                  <p>请完成下方验证</p>
                </div>
                <main><p>这里是正常内容。</p></main>
                </body></html>
                """));
    }

    @Test
    void ignores_visible_login_widget_on_content_page() {
        // 内容页里即使真的渲染出验证码表单，也不能把整页判成验证页。
        assertFalse(BrowserChallengeDetector.isChallenge("""
                <html><head><title>安全验证 - 示例文章 - 博客</title></head><body>
                <nav><a href="/">首页</a><a href="/archive">归档</a><a href="/about">关于</a></nav>
                <article>
                  <h1>如何写一个抓取脚本</h1>
                  <p>先观察页面结构，再编写搜索函数。这篇文章介绍基本步骤和常见问题。</p>
                  <p>评论前需要登录，登录框里可能带人机验证组件，但这不影响文章阅读。</p>
                </article>
                <form class="comment-form">
                  <div class="g-recaptcha"></div>
                  <button>提交评论</button>
                </form>
                </body></html>
                """));
    }

    @Test
    void ignores_standalone_recaptcha_widget_without_challenge_copy() {
        // 单独一个 reCAPTCHA 组件可能只是登录/评论表单，不能只凭它拦截整页。
        assertFalse(BrowserChallengeDetector.isChallenge(
                "<html><body><form><div class=\"g-recaptcha\"></div></form></body></html>"));
    }

    @Test
    void detects_dedicated_captcha_container_with_title() {
        assertTrue(BrowserChallengeDetector.isChallenge("""
                <html><head><title>安全验证</title></head><body>
                <div class="g-recaptcha"></div>
                </body></html>
                """));
    }

    @Test
    void detects_slider_captcha_widget() {
        assertTrue(BrowserChallengeDetector.isChallenge("""
                <html><head><title>访问验证</title></head><body>
                <div class="geetest_holder"><div class="geetest_slider"></div></div>
                </body></html>
                """));
    }

    @Test
    void detects_cloudflare_turnstile() {
        assertTrue(BrowserChallengeDetector.isChallenge("""
                <html><head><title>Just a moment...</title></head><body>
                <div class="cf-turnstile"></div>
                <iframe src="https://challenges.cloudflare.com/turnstile"></iframe>
                </body></html>
                """));
    }

    @Test
    void detects_interaction_text_signal() {
        assertTrue(BrowserChallengeDetector.isChallenge(
                "<html><body><p>请按住左边按钮，拖动滑块完成拼图</p></body></html>"));
    }

    @Test
    void ignores_script_text_that_mentions_captcha() {
        assertFalse(BrowserChallengeDetector.isChallenge("""
                <html><head><title>普通页面</title></head><body>
                <script>var message = "请输入验证码";</script>
                <p>欢迎访问。</p>
                </body></html>
                """));
    }

    @Test
    void script_policy_can_ignore_login_captcha_modal() {
        String html = """
                <html><head><title>安全验证</title></head><body>
                <div id="loginForm"><div class="g-recaptcha"></div></div>
                </body></html>
                """;
        assertTrue(BrowserChallengeDetector.isChallenge(html));
        assertFalse(BrowserChallengeDetector.isChallenge(html, List.of("#loginForm"), null));
    }

    @Test
    void script_policy_can_ignore_text_signal() {
        String html = "<html><body><p>请输入验证码</p></body></html>";
        assertTrue(BrowserChallengeDetector.isChallenge(html));
        assertFalse(BrowserChallengeDetector.isChallenge(html, null, List.of("请输入验证码")));
    }
}
