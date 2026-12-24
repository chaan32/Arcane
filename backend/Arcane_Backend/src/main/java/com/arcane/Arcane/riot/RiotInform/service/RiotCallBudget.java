package com.arcane.Arcane.riot.RiotInform.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Backend side of the Riot request ledger. It uses the same Redis keys and the same Lua scripts as the worker's
 * {@code RiotMatchBudget}, so the API and the worker spend one budget per key and routing.
 */
@Slf4j
@Component
public class RiotCallBudget {
    private static final RedisScript<List> ADMIT = RedisScript.of(
            new ClassPathResource("redis/riot-match-admit.lua"), List.class);
    private static final RedisScript<Long> RECORD = RedisScript.of(
            "local t = redis.call('TIME') local now = t[1] * 1000 + math.floor(t[2] / 1000) "
                    + "redis.call('ZADD', KEYS[1], now, ARGV[1]) redis.call('PEXPIRE', KEYS[1], 120000) return 1",
            Long.class);
    private static final RedisScript<Long> COOLDOWN = RedisScript.of(
            new ClassPathResource("redis/riot-match-cooldown.lua"), Long.class);

    /** Riot counts the application limit per routing host. Tags must match the worker's. */
    public enum Routing {
        ASIA("{riot-match-asia}"), KR("{riot-match-kr}");

        private final String tag;

        Routing(String tag) {
            this.tag = tag;
        }
    }

    /** Names are part of the Redis key for method cooldowns, so they must match the worker's. */
    public enum Method { IDS, DETAIL, TIMELINE, ACCOUNT, SUMMONER, LEAGUE, MASTERY }

    /** Result of a reservation attempt. */
    public record Admission(boolean allowed, long waitMs) {
    }

    private final StringRedisTemplate redis;
    private final int shortLimit;
    private final int longLimit;
    private final String namespace;

    public RiotCallBudget(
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

    /** Reserves one request for this key. A Redis outage lets the call through, as it ran unthrottled before. */
    public Admission admit(Routing routing, Method method, String token) {
        String key = credentialKey(routing, token);
        List<String> keys = List.of(sharedCooldown(routing), key + ":cooldown", key + ":cooldown:" + method.name(),
                key + ":requests");
        List<?> result;
        try {
            result = redis.execute(ADMIT, keys, Integer.toString(shortLimit), Integer.toString(longLimit),
                    UUID.randomUUID().toString());
        } catch (DataAccessException unavailable) {
            log.warn("Riot 호출 장부를 확인하지 못해 제한 없이 진행합니다. routing={} method={}", routing, method);
            return new Admission(true, 0L);
        }
        if (result == null || result.size() != 2) {
            return new Admission(true, 0L);
        }
        if (((Number) result.get(0)).intValue() == 0) {
            return new Admission(false, ((Number) result.get(1)).longValue());
        }
        return new Admission(true, 0L);
    }

    /**
     * Writes down one request that was already sent, without checking the limit. Used when the gateway chose the key:
     * the usage is only known after the response, which is what makes this design race with other callers.
     */
    public void record(Routing routing, String token) {
        try {
            redis.execute(RECORD, List.of(credentialKey(routing, token) + ":requests"), UUID.randomUUID().toString());
        } catch (DataAccessException unavailable) {
            log.warn("Riot 호출 사용량을 기록하지 못했습니다. routing={}", routing);
        }
    }

    /** Records a 429 that Riot returned so every caller of this key backs off. */
    public void markLimited(Routing routing, Method method, String token, String scope, long retryAfterSeconds) {
        String key;
        if ("application".equalsIgnoreCase(scope)) {
            key = credentialKey(routing, token) + ":cooldown";
        } else if ("method".equalsIgnoreCase(scope)) {
            key = credentialKey(routing, token) + ":cooldown:" + method.name();
        } else {
            key = sharedCooldown(routing);
        }
        try {
            redis.execute(COOLDOWN, List.of(key), Long.toString(Math.max(1L, retryAfterSeconds) * 1000L));
        } catch (DataAccessException unavailable) {
            log.warn("Riot 429 대기 상태를 기록하지 못했습니다. routing={} method={}", routing, method);
        }
    }

    private String prefix(Routing routing) {
        return namespace + ":" + routing.tag + ":";
    }

    private String sharedCooldown(Routing routing) {
        return prefix(routing) + "cooldown";
    }

    String credentialKey(Routing routing, String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return prefix(routing) + "credential:" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
