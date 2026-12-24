package com.arcane.Arcane.common.Cache;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 만료 시간이 있는 메모리 캐시. 같은 키를 동시에 요청해도 loader는 한 번만 실행된다(그동안 같은 키 요청은 기다린다).
 * loader가 예외를 던지면 캐시하지 않는다. loader 안에서 이 캐시를 다시 부르면 안 된다.
 * shortcut: 서버 한 대 기준 메모리 캐시라 서버가 여러 대면 각자 가진다, 그때는 Redis로 옮긴다.
 */
public final class TtlCache<K, V> {
    /** 확인 예외를 던질 수 있는 loader. */
    @FunctionalInterface
    public interface Loader<V, E extends Exception> {
        V load() throws E;
    }

    private static final class LoadFailure extends RuntimeException {
        LoadFailure(Exception cause) {
            super(cause);
        }
    }

    private record Entry<V>(V value, long expiresAtNanos) {}

    private final ConcurrentHashMap<K, Entry<V>> entries = new ConcurrentHashMap<>();
    private final long ttlNanos;
    private final int maxSize;

    public TtlCache(Duration ttl, int maxSize) {
        this.ttlNanos = ttl.toNanos();
        this.maxSize = maxSize;
    }

    @SuppressWarnings("unchecked")
    public <E extends Exception> V get(K key, Loader<V, E> loader) throws E {
        try {
            return load(key, loader);
        } catch (LoadFailure failure) {
            if (failure.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw (E) failure.getCause();
        }
    }

    private <E extends Exception> V load(K key, Loader<V, E> loader) {
        long now = System.nanoTime();
        Entry<V> hit = entries.get(key);
        if (hit != null && hit.expiresAtNanos() - now > 0) {
            return hit.value();
        }
        if (entries.size() >= maxSize) {
            entries.values().removeIf(entry -> entry.expiresAtNanos() - now <= 0);
            if (entries.size() >= maxSize) {
                entries.clear();
            }
        }
        return entries.compute(key, (k, current) -> {
            long checkedAt = System.nanoTime();
            if (current != null && current.expiresAtNanos() - checkedAt > 0) {
                return current;
            }
            try {
                return new Entry<>(loader.load(), checkedAt + ttlNanos);
            } catch (Exception failure) {
                throw new LoadFailure(failure);
            }
        }).value();
    }

    public int size() {
        return entries.size();
    }
}
