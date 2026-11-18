package com.elaina.search.manager;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimiterManagerTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @InjectMocks
    private RateLimiterManager manager;

    @Test
    void allows_request_when_redis_returns_one() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(),
                any(), any(), any(), any())).thenReturn(1L);
        manager.checkRate("user:1", "agent-chat", 1.0);
    }

    @Test
    void rejects_request_when_redis_returns_zero() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(),
                any(), any(), any(), any())).thenReturn(0L);
        BusinessException error = assertThrows(BusinessException.class,
                () -> manager.checkRate("user:1", "agent-chat", 1.0));
        org.junit.jupiter.api.Assertions.assertEquals(
                ErrorCode.TOO_MANY_REQUEST_ERROR.getCode(), error.getCode());
    }

    @Test
    void fails_closed_when_redis_unavailable() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(),
                any(), any(), any(), any()))
                .thenThrow(new RedisConnectionFailureException("down"));
        BusinessException error = assertThrows(BusinessException.class,
                () -> manager.checkRate("user:1", "agent-chat", 1.0));
        org.junit.jupiter.api.Assertions.assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), error.getCode());
    }
}
