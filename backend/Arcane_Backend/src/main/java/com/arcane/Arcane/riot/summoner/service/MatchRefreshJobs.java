package com.arcane.Arcane.riot.summoner.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Slf4j
@Service
public class MatchRefreshJobs {
    private static final RedisScript<String> ENQUEUE = RedisScript.of("""
            local active = redis.call('GET', KEYS[1])
            if active then return active end
            redis.call('SET', KEYS[1], ARGV[1], 'EX', 600)
            redis.call('SET', KEYS[2], ARGV[2], 'EX', 600)
            return ARGV[1]
            """, String.class);
    private static final RedisScript<Long> PUBLISH_FAILED = RedisScript.of("""
            if redis.call('GET', KEYS[2]) ~= ARGV[2] then return 0 end
            redis.call('SET', KEYS[2], ARGV[3], 'EX', 3600)
            if redis.call('GET', KEYS[1]) == ARGV[1] then redis.call('DEL', KEYS[1]) end
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final KafkaTemplate<String, Object> kafka;
    private final String topic;
    private final String prefix;

    public MatchRefreshJobs(StringRedisTemplate redis, KafkaTemplate<String, Object> kafka,
                            @Value("${arcane.kafka.topics.match-refresh-requested:arcane.match.refresh.requested}") String topic,
                            @Value("${ARCANE_MATCH_REFRESH_NAMESPACE:arcane}") String namespace) {
        this.redis = redis;
        this.kafka = kafka;
        this.topic = topic;
        this.prefix = namespace + ":{match-refresh}:";
    }

    public UUID enqueue(long summonerId) {
        UUID newId = UUID.randomUUID();
        var keys = List.of(prefix + "active:" + summonerId, prefix + "job:" + newId);
        String queued = summonerId + ":QUEUED";
        String accepted = redis.execute(ENQUEUE, keys, newId.toString(), queued);
        if (accepted == null) {
            throw new IllegalStateException("전적 갱신 작업 상태를 저장하지 못했습니다.");
        }
        if (newId.toString().equals(accepted)) {
            try {
                kafka.send(topic, Long.toString(summonerId), new Request(newId, summonerId))
                        .whenComplete((result, error) -> {
                            if (error != null) markPublishFailed(keys, newId, summonerId, queued, error);
                        });
            } catch (RuntimeException error) {
                markPublishFailed(keys, newId, summonerId, queued, error);
                throw error;
            }
        }
        return UUID.fromString(accepted);
    }

    public Job status(UUID jobId) {
        String value = redis.opsForValue().get(prefix + "job:" + jobId);
        if (value == null) return null;
        String[] fields = value.split(":", 3);
        return new Job(Long.parseLong(fields[0]), Status.valueOf(fields[1]));
    }

    private void markPublishFailed(List<String> keys, UUID id, long summonerId, String queued, Throwable error) {
        log.warn("Match refresh publish failed. jobId={}", id, error);
        redis.execute(PUBLISH_FAILED, keys, id.toString(), queued, summonerId + ":FAILED");
    }

    public record Request(UUID jobId, long summonerId) {}
    public record Job(long summonerId, Status status) {}
    public enum Status { QUEUED, RUNNING, WAITING, COMPLETED, FAILED }
}
