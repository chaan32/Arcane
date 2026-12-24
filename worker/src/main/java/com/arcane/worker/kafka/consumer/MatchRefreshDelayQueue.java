package com.arcane.worker.kafka.consumer;

import com.arcane.worker.kafka.event.dto.MatchRefreshRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Slf4j
@Component
public class MatchRefreshDelayQueue {
    private static final long MAX_DELAY_SECONDS = Duration.ofMinutes(10).toSeconds();
    // 한도 대기는 몇 초짜리가 많다. 6번이면 1분도 못 버텨 갱신이 FAILED로 끝나서 60번(약 5분)까지 허용한다.
    // 재시도할 때마다 이미 저장된 경기는 건너뛰므로 대기 중에도 진행은 남는다.
    private static final int MAX_DELAY_ATTEMPTS = 60;
    private static final RedisScript<Long> POSTPONE = RedisScript.of("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] or redis.call('GET', KEYS[2]) ~= ARGV[2] then
                return 0
            end
            local time = redis.call('TIME')
            local now = time[1] * 1000 + math.floor(time[2] / 1000)
            local delay = tonumber(ARGV[5])
            local ttl = delay + 600000
            redis.call('SET', KEYS[2], ARGV[3], 'PX', ttl)
            redis.call('PEXPIRE', KEYS[1], ttl)
            redis.call('ZADD', KEYS[3], now + delay, ARGV[4])
            return 1
            """, Long.class);

    // Move due jobs to a lease deadline in one operation, so two dispatchers cannot claim the same attempt.
    private static final RedisScript<List> CLAIM = RedisScript.of("""
            local time = redis.call('TIME')
            local now = time[1] * 1000 + math.floor(time[2] / 1000)
            local entries = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', now, 'LIMIT', 0, 16)
            local leaseUntil = now + 30000
            for _, entry in ipairs(entries) do
                redis.call('ZADD', KEYS[1], leaseUntil, entry)
            end
            table.insert(entries, 1, leaseUntil)
            return entries
            """, List.class);
    private static final RedisScript<Long> REMOVE_PUBLISHED = RedisScript.of("""
            local score = redis.call('ZSCORE', KEYS[1], ARGV[1])
            if score and tonumber(score) == tonumber(ARGV[2]) then
                return redis.call('ZREM', KEYS[1], ARGV[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final KafkaTemplate<String, Object> kafka;
    private final String topic;
    private final List<String> queueKey;

    public MatchRefreshDelayQueue(StringRedisTemplate redis, KafkaTemplate<String, Object> kafka,
            @Value("${arcane.kafka.topics.match-refresh-requested:arcane.match.refresh.requested}") String topic,
            @Value("${ARCANE_MATCH_REFRESH_NAMESPACE:arcane}") String namespace) {
        this.redis = redis;
        this.kafka = kafka;
        this.topic = topic;
        this.queueKey = List.of(namespace + ":{match-refresh}:delayed");
    }

    boolean postpone(MatchRefreshRequest request, List<String> activeJobKeys, String running, long retryAfterSeconds) {
        if (request.attempt() >= MAX_DELAY_ATTEMPTS || retryAfterSeconds <= 0 || retryAfterSeconds > MAX_DELAY_SECONDS) {
            return false;
        }
        int nextAttempt = request.attempt() + 1;
        String entry = request.jobId() + ":" + request.summonerId() + ":" + nextAttempt;
        List<String> keys = List.of(activeJobKeys.getFirst(), activeJobKeys.getLast(), queueKey.getFirst());
        Long result = redis.execute(POSTPONE, keys, request.jobId().toString(), running,
                request.summonerId() + ":WAITING:" + nextAttempt, entry,
                Long.toString(Duration.ofSeconds(retryAfterSeconds).toMillis()));
        if (result == null) {
            throw new IllegalStateException("Redis delayed match refresh returned no result.");
        }
        return result == 1L;
    }

    @Scheduled(fixedDelayString = "${ARCANE_MATCH_REFRESH_DISPATCH_INTERVAL_MS:500}")
    public void dispatchDueJobs() {
        List<?> claimed = redis.execute(CLAIM, queueKey);
        if (claimed == null || claimed.size() <= 1) return;
        String lease = Long.toString(((Number) claimed.getFirst()).longValue());
        for (Object value : claimed.subList(1, claimed.size())) {
            String entry = (String) value;
            publish(entry, lease);
        }
    }

    private void publish(String entry, String lease) {
        String[] fields = entry.split(":", 3);
        var request = new MatchRefreshRequest(UUID.fromString(fields[0]),
                Long.parseLong(fields[1]), Integer.parseInt(fields[2]));
        try {
            kafka.send(topic, Long.toString(request.summonerId()), request).whenComplete((result, error) -> {
                if (error != null) {
                    log.warn("Delayed match refresh publish failed. jobId={}", request.jobId(), error);
                    return;
                }
                try {
                    redis.execute(REMOVE_PUBLISHED, queueKey, entry, lease);
                } catch (RuntimeException unavailable) {
                    log.warn("Could not clear published match refresh from delayed queue. jobId={}",
                            request.jobId(), unavailable);
                }
            });
        } catch (RuntimeException error) {
            log.warn("Delayed match refresh publish failed. jobId={}", request.jobId(), error);
        }
    }
}
