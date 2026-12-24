package com.arcane.Arcane.common.Filter;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PublicApiRateLimitFilterTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final FilterChain chain = mock(FilterChain.class);

    private PublicApiRateLimitFilter filter(boolean enabled) {
        return new PublicApiRateLimitFilter(redis, enabled, 120, 300);
    }

    private MockHttpServletResponse run(PublicApiRateLimitFilter filter, String method, String uri) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.addHeader("X-Forwarded-For", "203.0.113.7");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    @Test
    @SuppressWarnings("unchecked")
    void overLimitReturns429WithRetryAfter() throws Exception {
        when(redis.execute(any(RedisScript.class), any(List.class), any(String.class), any(String.class)))
                .thenReturn(12_300L);

        MockHttpServletResponse response = run(filter(true), "GET", "/api/v1/summoner/tier");

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader("Retry-After")).isEqualTo("13");
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void underLimitPassesAndSearchUsesOwnLimit() throws Exception {
        when(redis.execute(any(RedisScript.class), any(List.class), any(String.class), eq("300"))).thenReturn(0L);

        MockHttpServletResponse response = run(filter(true), "GET", "/api/v1/summoner/contain/hide");

        assertThat(response.getStatus()).isEqualTo(200);
        verify(chain).doFilter(any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisFailureFailsOpen() throws Exception {
        when(redis.execute(any(RedisScript.class), any(List.class), any(String.class), any(String.class)))
                .thenThrow(new IllegalStateException("redis down"));

        run(filter(true), "GET", "/api/v1/summoner/profile");

        verify(chain).doFilter(any(), any());
    }

    @Test
    void otherPathsOptionsAndDisabledSkipRedis() throws Exception {
        run(filter(true), "GET", "/api/v1/guides");
        run(filter(true), "OPTIONS", "/api/v1/summoner/tier");
        run(filter(false), "GET", "/api/v1/summoner/tier");

        verify(redis, never()).execute(any(RedisScript.class), any(List.class), any(String.class), any(String.class));
    }
}
