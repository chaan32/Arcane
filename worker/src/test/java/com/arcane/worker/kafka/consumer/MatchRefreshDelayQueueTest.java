package com.arcane.worker.kafka.consumer;

import com.arcane.worker.kafka.event.dto.MatchRefreshRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@EnabledIfEnvironmentVariable(named = "ARCANE_TEST_REDIS_PORT", matches = "[0-9]+")
class MatchRefreshDelayQueueTest {
    @Test
    void waitsUntilDueAndRemovesWorkOnlyAfterKafkaAcknowledges() {
        var config = new RedisStandaloneConfiguration("127.0.0.1",
                Integer.parseInt(System.getenv("ARCANE_TEST_REDIS_PORT")));
        config.setDatabase(Integer.parseInt(System.getenv().getOrDefault("ARCANE_TEST_REDIS_DATABASE", "13")));
        var connection = new LettuceConnectionFactory(config);
        connection.afterPropertiesSet();

        String namespace = "delay-test-" + UUID.randomUUID();
        String prefix = namespace + ":{match-refresh}:";
        var redis = new StringRedisTemplate(connection);
        UUID jobId = UUID.randomUUID();
        String active = prefix + "active:42";
        String job = prefix + "job:" + jobId;
        String delayed = prefix + "delayed";

        try {
            var kafka = mockKafka();
            var publication = new CompletableFuture<SendResult<String, Object>>();
            when(kafka.send("refresh-test", "42", new MatchRefreshRequest(jobId, 42L, 1)))
                    .thenReturn(publication);
            var firstDispatcher = new MatchRefreshDelayQueue(redis, kafka, "refresh-test", namespace);
            var secondDispatcher = new MatchRefreshDelayQueue(redis, kafka, "refresh-test", namespace);

            redis.opsForValue().set(active, jobId.toString(), Duration.ofMinutes(1));
            redis.opsForValue().set(job, "42:RUNNING:0", Duration.ofMinutes(1));
            assertThat(firstDispatcher.postpone(new MatchRefreshRequest(jobId, 42L, 0),
                    List.of(active, job), "42:RUNNING:0", 2)).isTrue();
            assertThat(redis.opsForValue().get(job)).isEqualTo("42:WAITING:1");

            secondDispatcher.dispatchDueJobs();
            verifyNoInteractions(kafka);

            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
                firstDispatcher.dispatchDueJobs();
                verify(kafka).send("refresh-test", "42", new MatchRefreshRequest(jobId, 42L, 1));
            });
            secondDispatcher.dispatchDueJobs();
            verify(kafka).send("refresh-test", "42", new MatchRefreshRequest(jobId, 42L, 1));
            assertThat(redis.opsForZSet().zCard(delayed)).isEqualTo(1L);

            publication.complete(null);
            assertThat(redis.opsForZSet().zCard(delayed)).isZero();
        } finally {
            redis.delete(List.of(active, job, delayed));
            connection.destroy();
        }
    }

    @SuppressWarnings("unchecked")
    private KafkaTemplate<String, Object> mockKafka() {
        return mock(KafkaTemplate.class);
    }
}
