package com.arcane.Arcane.common.Cache;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TtlCacheTest {
    @Test
    void loadsOnceWhileFreshAndAgainAfterExpiry() throws Exception {
        var cache = new TtlCache<String, Integer>(Duration.ofMillis(80), 10);
        var calls = new AtomicInteger();

        assertThat(cache.get("a", calls::incrementAndGet)).isEqualTo(1);
        assertThat(cache.get("a", calls::incrementAndGet)).isEqualTo(1);
        assertThat(cache.get("b", calls::incrementAndGet)).isEqualTo(2);
        Thread.sleep(120);
        assertThat(cache.get("a", calls::incrementAndGet)).isEqualTo(3);
    }

    @Test
    void doesNotCacheFailuresAndPassesCheckedExceptionsThrough() {
        var cache = new TtlCache<String, String>(Duration.ofSeconds(5), 10);
        var calls = new AtomicInteger();

        assertThatThrownBy(() -> cache.get("k", () -> { calls.incrementAndGet(); throw new java.io.IOException("riot down"); }))
                .isInstanceOf(java.io.IOException.class).hasMessage("riot down");
        assertThatThrownBy(() -> cache.get("k", () -> { calls.incrementAndGet(); throw new IllegalStateException("boom"); }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(cache.get("k", () -> "ok")).isEqualTo("ok");
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void concurrentRequestsForTheSameKeyRunTheLoaderOnce() throws Exception {
        var cache = new TtlCache<String, Integer>(Duration.ofSeconds(5), 10);
        var calls = new AtomicInteger();
        var pool = Executors.newFixedThreadPool(8);
        var start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return cache.get("same", () -> { sleep(100); return calls.incrementAndGet(); });
            }));
        }
        start.countDown();
        for (var result : results) assertThat(result.get(5, TimeUnit.SECONDS)).isEqualTo(1);
        pool.shutdown();

        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void staysWithinMaxSize() throws Exception {
        var cache = new TtlCache<Integer, Integer>(Duration.ofSeconds(5), 3);
        for (int i = 0; i < 10; i++) cache.get(i, () -> 1);

        assertThat(cache.size()).isLessThanOrEqualTo(3);
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
