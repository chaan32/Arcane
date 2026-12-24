package com.arcane.Arcane.common.Filter;

import com.arcane.Arcane.common.Logging.ApiLogSupport;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 익명으로 열려 있고 Riot 호출 또는 무거운 조회로 이어지는 소환사 API의 IP별 분당 요청 제한.
 * 한도를 넘으면 429와 Retry-After를 돌려주고, Redis가 죽으면 제한 없이 통과시킨다.
 */
@Component
public class PublicApiRateLimitFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(PublicApiRateLimitFilter.class);
    private static final long WINDOW_MS = 60_000;

    // 고정 창 카운터. 한도를 넘으면 남은 시간(ms)을, 아니면 0을 돌려준다.
    private static final DefaultRedisScript<Long> HIT = new DefaultRedisScript<>("""
            local n = redis.call('INCR', KEYS[1])
            if n == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
            if n > tonumber(ARGV[2]) then return math.max(redis.call('PTTL', KEYS[1]), 1000) end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final boolean enabled;
    private final int summonerPerMinute;
    private final int searchPerMinute;

    public PublicApiRateLimitFilter(
            StringRedisTemplate redis,
            @Value("${arcane.rate-limit.enabled:true}") boolean enabled,
            @Value("${arcane.rate-limit.summoner-per-minute:120}") int summonerPerMinute,
            @Value("${arcane.rate-limit.search-per-minute:300}") int searchPerMinute) {
        this.redis = redis;
        this.enabled = enabled;
        this.summonerPerMinute = summonerPerMinute;
        this.searchPerMinute = searchPerMinute;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !enabled || HttpMethod.OPTIONS.matches(request.getMethod()) || group(request.getRequestURI()) == null;
    }

    // 자동완성과 검색은 키 입력마다 호출되므로 따로 더 넉넉하게 둔다.
    private static String group(String uri) {
        if (uri.startsWith("/api/v1/summoner/contain/") || uri.startsWith("/api/v1/summoner/search/")) {
            return "search";
        }
        if (uri.startsWith("/api/v1/summoner/") || uri.startsWith("/api/v1/additionalData/")) {
            return "summoner";
        }
        return null;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String group = group(request.getRequestURI());
        int limit = group.equals("search") ? searchPerMinute : summonerPerMinute;
        // shortcut: X-Forwarded-For 첫 값을 믿는다. nginx가 덮어쓰는 배포(127.0.0.1 바인딩)에서만 안전하고, API를 직접 노출하면 헤더로 우회된다.
        String ip = DigestUtils.md5DigestAsHex(ApiLogSupport.clientIp(request).getBytes(StandardCharsets.UTF_8));

        Long waitMs = null;
        try {
            waitMs = redis.execute(HIT, List.of("arcane:rate:" + group + ":" + ip),
                    Long.toString(WINDOW_MS), Integer.toString(limit));
        } catch (RuntimeException e) {
            log.warn("rate limit skipped, redis unavailable: {}", e.toString());
        }

        if (waitMs != null && waitMs > 0) {
            response.setStatus(429);
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString((waitMs + 999) / 1000));
            response.setContentType("application/problem+json;charset=UTF-8");
            response.getWriter().write("{\"status\":429,\"title\":\"Too Many Requests\","
                    + "\"detail\":\"요청이 너무 많습니다. 잠시 후 다시 시도해 주세요.\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}
