package com.elaina.search.script.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class ScriptCookieStoreTest {

    @Test
    void saves_and_reads_cookie_state() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> operations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(operations);
        when(operations.get(anyString())).thenReturn("{\"cookie\":\"a=1\",\"userAgent\":\"ua\"}");

        ScriptCookieStore store = new ScriptCookieStore(redisTemplate);
        assertEquals("a=1", store.cookieHeader("age", 7L));
        assertEquals("ua", store.userAgent("age", 7L));
    }

    @Test
    void writes_with_ttl() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> operations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(operations);

        new ScriptCookieStore(redisTemplate).save("age", 7L, "a=1", "ua");

        verify(operations).set(anyString(), anyString(), eq(Duration.ofMinutes(10)));
    }
}
