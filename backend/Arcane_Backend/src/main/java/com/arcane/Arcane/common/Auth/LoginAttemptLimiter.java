package com.arcane.Arcane.common.Auth;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

@Component
@RequiredArgsConstructor
public class LoginAttemptLimiter {
    private static final DefaultRedisScript<Long> RESERVE = new DefaultRedisScript<>("""
            local wait = 0
            for i, key in ipairs(KEYS) do
                if tonumber(redis.call('GET', key) or '0') >= tonumber(ARGV[i * 2 - 1]) then
                    wait = math.max(wait, redis.call('PTTL', key), 1)
                end
            end
            if wait > 0 then return wait end
            for i, key in ipairs(KEYS) do
                if redis.call('INCR', key) == 1 then
                    redis.call('PEXPIRE', key, ARGV[i * 2])
                end
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;

    public void reserve(String loginId, String clientAddress) {
        String prefix = "arcane:{login-attempts}:";
        String account = loginId == null ? "" : loginId.strip().toLowerCase(Locale.ROOT);
        String ip = DigestUtils.md5DigestAsHex(clientAddress.getBytes(StandardCharsets.UTF_8));
        String id = DigestUtils.md5DigestAsHex(account.getBytes(StandardCharsets.UTF_8));
        Long wait = redis.execute(RESERVE, List.of(prefix + "ip:" + ip, prefix + "account:" + id,
                prefix + "pair:" + ip + ":" + id), "60", "60000", "24", "300000", "8", "60000");
        if (wait == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "로그인 요청을 처리할 수 없습니다.");
        }
        if (wait > 0) {
            var problem = new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "로그인 시도가 너무 많습니다.");
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, problem.getReason()) {
                @Override
                public HttpHeaders getHeaders() {
                    HttpHeaders headers = new HttpHeaders();
                    headers.set(HttpHeaders.RETRY_AFTER, Long.toString((wait + 999) / 1000));
                    return headers;
                }
            };
        }
    }
}
