package com.arcane.Arcane.riot.RiotInform.service;

import com.arcane.Arcane.riot.RiotInform.service.RiotCallBudget.Method;
import com.arcane.Arcane.riot.RiotInform.service.RiotCallBudget.Routing;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "ARCANE_TEST_REDIS_PORT", matches = "[0-9]+")
class RiotCallBudgetRedisTest {
    private final String namespace = "budget-test-" + UUID.randomUUID();
    private LettuceConnectionFactory connection;
    private StringRedisTemplate redis;

    @BeforeEach
    void connect() {
        var config = new RedisStandaloneConfiguration("127.0.0.1", Integer.parseInt(System.getenv("ARCANE_TEST_REDIS_PORT")));
        config.setDatabase(Integer.parseInt(System.getenv().getOrDefault("ARCANE_TEST_REDIS_DATABASE", "13")));
        connection = new LettuceConnectionFactory(config);
        connection.afterPropertiesSet();
        redis = new StringRedisTemplate(connection);
    }

    @AfterEach
    void disconnect() {
        connection.destroy();
    }

    private RiotCallBudget budget(int shortLimit, int longLimit) {
        return new RiotCallBudget(redis, shortLimit, longLimit, namespace);
    }

    @Test
    void differentMethodsOnOneRoutingSpendTheSameLedgerAndRoutingsStaySeparate() {
        var budget = budget(100, 2);
        assertThat(budget.admit(Routing.ASIA, Method.ACCOUNT, "k").allowed()).isTrue();
        assertThat(budget.admit(Routing.ASIA, Method.IDS, "k").allowed()).isTrue();
        assertThat(budget.admit(Routing.ASIA, Method.DETAIL, "k").allowed()).isFalse();
        assertThat(budget.admit(Routing.KR, Method.SUMMONER, "k").allowed()).isTrue();
        assertThat(budget.admit(Routing.ASIA, Method.DETAIL, "other").allowed()).isTrue();
    }

    @Test
    void twoBackendsCannotSpendTheSameFinalRequest() throws Exception {
        var first = budget(100, 1);
        var second = budget(100, 1);
        var results = new java.util.concurrent.ConcurrentLinkedQueue<Boolean>();
        var threads = new java.util.ArrayList<Thread>();
        for (int i = 0; i < 10; i++) {
            var b = i % 2 == 0 ? first : second;
            threads.add(Thread.ofPlatform().start(() -> results.add(b.admit(Routing.ASIA, Method.IDS, "k").allowed())));
        }
        for (var t : threads) t.join();
        assertThat(results.stream().filter(Boolean::booleanValue).count()).isEqualTo(1);
    }

    @Test
    void anApplicationCooldownBlocksEveryMethodOfThatKeyUntilItEnds() {
        var budget = budget(100, 100);
        budget.markLimited(Routing.ASIA, Method.IDS, "k", "application", 20);
        var denied = budget.admit(Routing.ASIA, Method.ACCOUNT, "k");
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.waitMs()).isGreaterThan(1000);
        assertThat(budget.admit(Routing.KR, Method.SUMMONER, "k").allowed()).isTrue();
    }
}
