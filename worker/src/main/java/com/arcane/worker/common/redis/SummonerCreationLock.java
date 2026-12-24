package com.arcane.worker.common.redis;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Component
@RequiredArgsConstructor
@Slf4j
public class SummonerCreationLock {
    // The API and Worker use this same key and ownership protocol for primary PUUIDs.
    private static final String PREFIX = "arcane:summoner:create:";
    private static final Duration LEASE = Duration.ofSeconds(10);
    private static final Duration WAIT = Duration.ofSeconds(1);
    private static final RedisScript<Long> RELEASE = RedisScript.of("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;

    public <T> T execute(String primaryPuuid, Supplier<T> write) {
        String key = PREFIX + primaryPuuid;
        String owner = UUID.randomUUID().toString();
        if (!tryAcquire(key, owner)) {
            // Both callers use the MySQL unique PUUID constraint and an idempotent insert.
            return write.get();
        }
        try {
            return write.get();
        } finally {
            try {
                redis.execute(RELEASE, List.of(key), owner);
            } catch (DataAccessException ex) {
                log.warn("Could not release summoner creation lock; Redis lease will expire.", ex);
            }
        }
    }

    private boolean tryAcquire(String key, String owner) {
        long deadline = System.nanoTime() + WAIT.toNanos();
        do {
            try {
                if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, owner, LEASE))) {
                    return true;
                }
                Thread.sleep(40);
            } catch (DataAccessException ex) {
                log.warn("Summoner creation lock is unavailable; using the MySQL unique constraint.", ex);
                return false;
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted waiting for the summoner creation lock.", ex);
            }
        } while (System.nanoTime() < deadline);
        return false;
    }
}
