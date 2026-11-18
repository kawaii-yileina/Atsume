package com.elaina.search.model.captcha;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.elaina.search.model.vo.captcha.CaptchaChallengeVO;

import org.junit.jupiter.api.Test;

class CaptchaChallengeCollectorTest {

    @Test
    void deduplicates_same_source_and_url() {
        CaptchaChallengeCollector collector = new CaptchaChallengeCollector();
        collector.add(new CaptchaChallengeVO("1", "bing", "https://www.bing.com/a", null, "PENDING"));
        collector.add(new CaptchaChallengeVO("2", "bing", "https://www.bing.com/a", null, "PENDING"));
        collector.add(new CaptchaChallengeVO("3", "bing", "https://www.bing.com/b", null, "PENDING"));

        assertEquals(2, collector.snapshot().size());
    }
}
