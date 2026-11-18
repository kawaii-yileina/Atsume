package com.elaina.search.datasource.web.captcha;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.elaina.search.datasource.web.browser.BrowserPageFetcher;
import com.elaina.search.datasource.web.browser.BrowserProxyPool;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.script.engine.ScriptCookieStore;

import org.junit.jupiter.api.Test;

class CaptchaSessionServiceTest {

    @Test
    void requires_login() {
        BrowserPageFetcher fetcher = mock(BrowserPageFetcher.class);
        when(fetcher.available()).thenReturn(true);
        CaptchaSessionService service = new CaptchaSessionService(fetcher,
                mock(BrowserProxyPool.class), mock(ScriptCookieStore.class));

        assertThrows(BusinessException.class,
                () -> service.start("bing", "https://www.bing.com/search?q=java", null));
    }

    @Test
    void rejects_when_browser_unavailable() {
        BrowserPageFetcher fetcher = mock(BrowserPageFetcher.class);
        when(fetcher.available()).thenReturn(false);
        CaptchaSessionService service = new CaptchaSessionService(fetcher,
                mock(BrowserProxyPool.class), mock(ScriptCookieStore.class));

        assertThrows(BusinessException.class,
                () -> service.start("bing", "https://www.bing.com/search?q=java", 1L));
    }
}
