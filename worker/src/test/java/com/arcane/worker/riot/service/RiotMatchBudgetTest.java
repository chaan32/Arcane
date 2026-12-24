package com.arcane.worker.riot.service;

import com.arcane.worker.exception.fail.RiotApiRateLimitException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static com.arcane.worker.riot.service.RiotMatchBudget.Method.ACCOUNT;
import static com.arcane.worker.riot.service.RiotMatchBudget.Method.DETAIL;
import static com.arcane.worker.riot.service.RiotMatchBudget.Method.IDS;
import static com.arcane.worker.riot.service.RiotMatchBudget.Method.SUMMONER;
import static com.arcane.worker.riot.service.RiotMatchBudget.Routing.ASIA;
import static com.arcane.worker.riot.service.RiotMatchBudget.Routing.KR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@EnabledIfEnvironmentVariable(named = "ARCANE_TEST_REDIS_PORT", matches = "[0-9]+")
class RiotMatchBudgetTest {
    private static final List<String> KEYS = List.of("fixture-key-1", "fixture-key-2");
    private final String namespace = "budget-test-" + UUID.randomUUID();
    private LettuceConnectionFactory connection;
    private StringRedisTemplate redis;

    @BeforeEach
    void connect() {
        var config = new RedisStandaloneConfiguration("127.0.0.1",
                Integer.parseInt(System.getenv("ARCANE_TEST_REDIS_PORT")));
        config.setDatabase(Integer.parseInt(System.getenv().getOrDefault("ARCANE_TEST_REDIS_DATABASE", "13")));
        connection = new LettuceConnectionFactory(config);
        connection.afterPropertiesSet();
        redis = new StringRedisTemplate(connection);
    }

    @AfterEach
    void disconnect() {
        connection.destroy();
    }

    @Test
    void twoWorkersCannotSpendTheSameFinalRequest() throws Exception {
        var first = budget(100, 2);
        var second = budget(100, 2);
        assertThat(first.acquire(IDS, KEYS)).isZero();
        var start = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(12)) {
            var requests = IntStream.range(0, 12).mapToObj(i -> executor.submit(() -> {
                if (!start.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timed out waiting for the other requests");
                }
                try {
                    return (i % 2 == 0 ? first : second).acquire(IDS, KEYS);
                } catch (RiotApiRateLimitException blocked) {
                    return -1;
                }
            })).toList();
            start.countDown();

            var decisions = new java.util.ArrayList<Integer>();
            for (var request : requests) {
                decisions.add(request.get(10, TimeUnit.SECONDS));
            }
            assertThat(decisions.stream().filter(slot -> slot == 0).count()).isEqualTo(1);
            assertThat(decisions.stream().filter(slot -> slot == 1).count()).isEqualTo(2);
            assertThat(decisions.stream().filter(slot -> slot == -1).count()).isEqualTo(9);
        }
    }

    @Test
    void observesMethodCooldownAcrossWorkersAndNeverShortensIt() {
        var first = budget(100, 100);
        var second = budget(100, 100);

        first.markLimited(IDS, KEYS.getFirst(), "method", 15);
        second.markLimited(IDS, KEYS.getFirst(), "method", 1);

        assertThat(second.acquire(IDS, KEYS)).isEqualTo(1);
        assertThat(second.acquire(DETAIL, KEYS)).isZero();
        assertThatThrownBy(() -> second.acquire(IDS, List.of(KEYS.getFirst())))
                .isInstanceOfSatisfying(RiotApiRateLimitException.class,
                        failure -> assertThat(failure.getRetryAfterSeconds()).isGreaterThan(1L));
    }

    @Test
    void sharedCooldownDeniesBothCredentials() {
        var first = budget(100, 100);
        var second = budget(100, 100);

        assertThat(first.markLimited(IDS, KEYS.getFirst(), "service", 3)).isFalse();

        assertThatThrownBy(() -> second.acquire(DETAIL, KEYS))
                .isInstanceOf(RiotApiRateLimitException.class);
    }

    @Test
    void theShortWindowRecoversBeforeTheLongWindow() {
        var limiter = budget(1, 2);
        var key = List.of(KEYS.getFirst());
        assertThat(limiter.acquire(IDS, key)).isZero();
        assertThatThrownBy(() -> limiter.acquire(IDS, key))
                .isInstanceOfSatisfying(RiotApiRateLimitException.class,
                        failure -> assertThat(failure.getRetryAfterSeconds()).isEqualTo(1L));

        await().atMost(Duration.ofSeconds(3)).ignoreException(RiotApiRateLimitException.class)
                .untilAsserted(() -> assertThat(limiter.acquire(IDS, key)).isZero());
        assertThatThrownBy(() -> limiter.acquire(IDS, key))
                .isInstanceOfSatisfying(RiotApiRateLimitException.class,
                        failure -> assertThat(failure.getRetryAfterSeconds()).isGreaterThan(1L));
    }

    @Test
    void differentMethodsOnTheSameRoutingSpendTheSameLedger() {
        var limiter = budget(100, 2);
        var key = List.of(KEYS.getFirst());
        assertThat(limiter.acquire(ASIA, ACCOUNT, key)).isZero();
        assertThat(limiter.acquire(ASIA, IDS, key)).isZero();
        assertThatThrownBy(() -> limiter.acquire(ASIA, DETAIL, key))
                .isInstanceOf(RiotApiRateLimitException.class);
    }

    @Test
    void eachRoutingKeepsItsOwnLedgerAndCooldown() {
        var limiter = budget(100, 1);
        var key = List.of(KEYS.getFirst());
        assertThat(limiter.acquire(ASIA, IDS, key)).isZero();
        assertThat(limiter.acquire(KR, SUMMONER, key)).isZero();
        assertThatThrownBy(() -> limiter.acquire(KR, SUMMONER, key))
                .isInstanceOf(RiotApiRateLimitException.class);

        limiter.markLimited(ASIA, IDS, KEYS.getFirst(), "application", 20);
        assertThat(limiter.acquire(KR, SUMMONER, List.of(KEYS.get(1)))).isZero();
        assertThatThrownBy(() -> budget(100, 100).acquire(ASIA, DETAIL, key))
                .isInstanceOf(RiotApiRateLimitException.class);
    }

    @Test
    void rankingCollectionLeavesRoomForUserRefreshes() {
        var limiter = budget(1000, 100);
        assertThat(admitted(() -> limiter.acquireBackground(ASIA, DETAIL, KEYS))).isEqualTo(140);
        assertThat(admitted(() -> limiter.acquire(ASIA, DETAIL, KEYS))).isEqualTo(60);
        assertThat(admitted(() -> limiter.acquireBackground(ASIA, DETAIL, KEYS))).isZero();
    }

    private static int admitted(Runnable request) {
        for (int count = 0; ; count++) {
            try {
                request.run();
            } catch (RiotApiRateLimitException blocked) {
                return count;
            }
        }
    }

    private RiotMatchBudget budget(int shortLimit, int longLimit) {
        return new RiotMatchBudget(redis, shortLimit, longLimit, namespace);
    }
}
