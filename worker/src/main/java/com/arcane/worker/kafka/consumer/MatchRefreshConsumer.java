package com.arcane.worker.kafka.consumer;

import com.arcane.worker.common.health.MatchRefreshConsumerHealth;
import com.arcane.worker.dataset.service.MatchDatasetPersistenceService;
import com.arcane.worker.exception.fail.RiotApiRateLimitException;
import com.arcane.worker.kafka.event.dto.MatchRefreshRequest;
import com.arcane.worker.riot.service.RiotMatchApiService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Component
public class MatchRefreshConsumer {
    private static final RedisScript<Long> START = RedisScript.of("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            local state = redis.call('GET', KEYS[2])
            if state ~= ARGV[2] and state ~= ARGV[3] and state ~= ARGV[4] then return 0 end
            redis.call('SET', KEYS[2], ARGV[3], 'EX', 600)
            redis.call('EXPIRE', KEYS[1], 600)
            return 1
            """, Long.class);
    private static final RedisScript<Long> FINISH = RedisScript.of("""
            if redis.call('GET', KEYS[2]) ~= ARGV[2] then return 0 end
            redis.call('SET', KEYS[2], ARGV[3], 'EX', 3600)
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                if ARGV[4] == '0' then redis.call('DEL', KEYS[1])
                else redis.call('EXPIRE', KEYS[1], ARGV[4]) end
            end
            return 1
            """, Long.class);

    private final ObjectMapper mapper;
    private final StringRedisTemplate redis;
    private final JdbcTemplate jdbc;
    private final RiotMatchApiService riot;
    private final MatchDatasetPersistenceService persistence;
    private final MatchRefreshDelayQueue delayQueue;
    private final String prefix;

    public MatchRefreshConsumer(ObjectMapper mapper, StringRedisTemplate redis, JdbcTemplate jdbc,
                                RiotMatchApiService riot, MatchDatasetPersistenceService persistence,
                                MatchRefreshDelayQueue delayQueue, @Value("${ARCANE_MATCH_REFRESH_NAMESPACE:arcane}") String namespace) {
        this.mapper = mapper;
        this.redis = redis;
        this.jdbc = jdbc;
        this.riot = riot;
        this.persistence = persistence;
        this.delayQueue = delayQueue;
        this.prefix = namespace + ":{match-refresh}:";
    }

    @KafkaListener(id = MatchRefreshConsumerHealth.LISTENER_ID, topics = "${arcane.kafka.topics.match-refresh-requested:arcane.match.refresh.requested}",
            groupId = "${spring.kafka.consumer.group-id}-match-refresh",
            properties = "auto.offset.reset=earliest",
            containerFactory = "datasetCollectKafkaListenerContainerFactory")
    public void consume(String message, Acknowledgment acknowledgment) throws Exception {
        MatchRefreshRequest request = mapper.readValue(message, MatchRefreshRequest.class);
        if (request.jobId() == null || request.summonerId() <= 0 || request.attempt() < 0) {
            throw new IllegalArgumentException("Invalid match refresh request");
        }
        long id = request.summonerId();
        String jobId = request.jobId().toString();
        List<String> keys = List.of(prefix + "active:" + id, prefix + "job:" + jobId);
        String running = id + ":RUNNING:" + request.attempt();
        String expected = request.attempt() == 0 ? id + ":QUEUED" : id + ":WAITING:" + request.attempt();
        String legacyRunning = request.attempt() == 0 ? id + ":RUNNING" : running;

        if (Long.valueOf(1).equals(redis.execute(START, keys, jobId, expected, running, legacyRunning))) {
            boolean completed = false;
            try {
                refresh(id, jobId);
                completed = true;
            } catch (RiotApiRateLimitException limited) {
                if (delayQueue.postpone(request, keys, running, limited.getRetryAfterSeconds())) {
                    acknowledgment.acknowledge();
                    return;
                }
                log.warn("Match refresh could not be deferred. jobId={}, attempt={}, retryAfterSeconds={}",
                        jobId, request.attempt(), limited.getRetryAfterSeconds());
            } catch (RuntimeException failure) {
                throw new WorkerJobFailure(failure, () ->
                        redis.execute(FINISH, keys, jobId, running, id + ":FAILED", "0"));
            }

            redis.execute(FINISH, keys, jobId, running,
                    id + (completed ? ":COMPLETED" : ":FAILED"), completed ? "900" : "0");
        }
        acknowledgment.acknowledge();
    }

    /** 대기 후 재시도할 때마다 ID 조회에 Riot 호출을 쓰지 않도록, 작업이 처음 받은 목록을 다시 쓴다. */
    List<String> matchIds(String jobId, String puuid) {
        String key = prefix + "ids:" + jobId;
        String saved = redis.opsForValue().get(key);
        if (saved != null) {
            return List.of(saved.split(","));
        }
        List<String> ids = riot.getMatchIdsByPuuid(puuid, 20, null).stream().distinct().toList();
        if (!ids.isEmpty()) {
            redis.opsForValue().set(key, String.join(",", ids), Duration.ofHours(1));
        }
        return ids;
    }

    private void refresh(long summonerId, String jobId) {
        String puuid = jdbc.queryForObject("SELECT puuid FROM summoner WHERE id = ?", String.class, summonerId);
        List<String> ids = matchIds(jobId, puuid);
        Set<String> stored = ids.isEmpty() ? Set.of() : Set.copyOf(new NamedParameterJdbcTemplate(jdbc).query("""
                SELECT m.match_id FROM match_info m JOIN match_participant p ON p.match_id = m.id
                WHERE m.match_id IN (:ids)
                GROUP BY m.id, m.match_id
                HAVING COUNT(DISTINCT p.summoner_id) = 10
                   AND SUM(CASE WHEN p.summoner_id = :summonerId THEN 1 ELSE 0 END) > 0
                """, Map.of("ids", ids, "summonerId", summonerId), (row, index) -> row.getString(1)));
        // 본인을 알아보지 못한 채 키 2 응답을 저장하면 그 경기가 본인 전적에 나오지 않는다.
        boolean secondKeyAllowed = !stored.containsAll(ids) && riot.canUseSecondKeyFor(puuid);
        for (String id : ids) {
            if (stored.contains(id)) continue;
            var match = riot.getMatchDetail(id, secondKeyAllowed);
            if (match != null && "CLASSIC".equals(match.path("info").path("gameMode").asText())) {
                persistence.persist(id, match, true, true);
            }
        }
        jdbc.update("UPDATE summoner SET update_at = CURRENT_TIMESTAMP, match_refreshed_at_ms = ? WHERE id = ?",
                System.currentTimeMillis(), summonerId);
    }
}
