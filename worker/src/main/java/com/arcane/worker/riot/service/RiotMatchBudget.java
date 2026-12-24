package com.arcane.worker.riot.service;

import com.arcane.worker.exception.fail.RiotApiRateLimitException;
import com.arcane.worker.exception.fail.RiotApiRetryableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Component
public class RiotMatchBudget {
    private static final RedisScript<List> ADMIT = RedisScript.of(
            new ClassPathResource("redis/riot-match-admit.lua"), List.class);
    private static final RedisScript<Long> COOLDOWN = RedisScript.of(
            new ClassPathResource("redis/riot-match-cooldown.lua"), Long.class);

    /** Riot counts the application limit per routing host, so every routing keeps its own ledger. */
    enum Routing {
        ASIA("{riot-match-asia}"), KR("{riot-match-kr}");

        private final String tag;

        Routing(String tag) {
            this.tag = tag;
        }
    }

    enum Method { IDS, DETAIL, ACCOUNT, SUMMONER, LEAGUE, MASTERY }

    private final StringRedisTemplate redis;
    private final int shortLimit;
    private final int longLimit;
    private final String namespace;

    public RiotMatchBudget(
            StringRedisTemplate redis,
            @Value("${RIOT_WORKER_MATCH_SHORT_LIMIT:20}") int shortLimit,
            @Value("${RIOT_WORKER_MATCH_LONG_LIMIT:100}") int longLimit,
            @Value("${RIOT_WORKER_MATCH_BUDGET_NAMESPACE:arcane}") String namespace
    ) {
        if (shortLimit <= 0 || longLimit <= 0 || !namespace.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("Riot request budgets must be positive and their namespace must be alphanumeric.");
        }
        this.redis = redis;
        this.shortLimit = shortLimit;
        this.longLimit = longLimit;
        this.namespace = namespace;
    }

    int acquire(Method method, List<String> credentials) {
        return acquire(Routing.ASIA, method, credentials);
    }

    int acquire(Routing routing, Method method, List<String> credentials) {
        return acquire(routing, method, credentials, longLimit);
    }

    /** 랭킹 수집용 예약. 2분 한도의 70%까지만 써서, 사용자 갱신이 바로 쓸 몫을 키마다 남긴다. */
    int acquireBackground(Routing routing, Method method, List<String> credentials) {
        return acquire(routing, method, credentials, Math.max(1, longLimit * 7 / 10));
    }

    private int acquire(Routing routing, Method method, List<String> credentials, int longLimit) {
        List<String> keys = new ArrayList<>();
        keys.add(sharedCooldown(routing));
        for (String token : credentials) {
            String key = credentialKey(routing, token);
            keys.add(key + ":cooldown");
            keys.add(key + ":cooldown:" + method.name());
            keys.add(key + ":requests");
        }

        List<?> result;
        try {
            result = redis.execute(ADMIT, keys, Integer.toString(shortLimit), Integer.toString(longLimit),
                    UUID.randomUUID().toString());
        } catch (DataAccessException unavailable) {
            throw new RiotApiRetryableException("Redis에서 Riot 호출 한도를 확인하지 못했습니다.", unavailable);
        }
        if (result == null || result.size() != 2) {
            throw new RiotApiRetryableException("Redis에서 Riot 호출 허가 응답을 받지 못했습니다.", null);
        }
        int selected = ((Number) result.get(0)).intValue();
        if (selected == 0) {
            long waitMs = ((Number) result.get(1)).longValue();
            long waitSeconds = Math.max(1L, (waitMs + 999L) / 1000L);
            throw new RiotApiRateLimitException("사용 가능한 Riot 호출 한도가 없습니다.", waitSeconds, false);
        }
        return selected - 1;
    }

    /** 이 키가 최근 2분 동안 장부에 남긴 호출 수. 읽기만 하며 호출을 예약하지 않는다. */
    int recentUse(String token) {
        Long used = redis.opsForZSet().count(credentialKey(Routing.ASIA, token) + ":requests",
                System.currentTimeMillis() - 120_000L, Double.POSITIVE_INFINITY);
        return used == null ? 0 : used.intValue();
    }

    int longLimit() {
        return longLimit;
    }

    boolean markLimited(Method method, String token, String scope, long retryAfterSeconds) {
        return markLimited(Routing.ASIA, method, token, scope, retryAfterSeconds);
    }

    boolean markLimited(Routing routing, Method method, String token, String scope, long retryAfterSeconds) {
        String key;
        boolean credentialScoped = true;
        if ("application".equalsIgnoreCase(scope)) {
            key = credentialKey(routing, token) + ":cooldown";
        } else if ("method".equalsIgnoreCase(scope)) {
            key = credentialKey(routing, token) + ":cooldown:" + method.name();
        } else {
            credentialScoped = false;
            key = sharedCooldown(routing);
        }

        long retryAfterMs = Math.max(1L, retryAfterSeconds) * 1000L;
        Long result;
        try {
            result = redis.execute(COOLDOWN, List.of(key), Long.toString(retryAfterMs));
        } catch (DataAccessException unavailable) {
            throw new RiotApiRetryableException("Redis에 Riot 대기 상태를 기록하지 못했습니다.", unavailable);
        }
        if (!Long.valueOf(1L).equals(result)) {
            throw new RiotApiRetryableException("Redis에서 Riot 대기 상태 저장 응답을 받지 못했습니다.", null);
        }
        return credentialScoped;
    }

    private String prefix(Routing routing) {
        return namespace + ":" + routing.tag + ":";
    }

    private String sharedCooldown(Routing routing) {
        return prefix(routing) + "cooldown";
    }

    private String credentialKey(Routing routing, String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return prefix(routing) + "credential:" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
