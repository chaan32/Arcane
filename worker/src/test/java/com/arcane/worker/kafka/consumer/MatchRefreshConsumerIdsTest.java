package com.arcane.worker.kafka.consumer;

import com.arcane.worker.riot.service.RiotMatchApiService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class MatchRefreshConsumerIdsTest {
    private static final String KEY = "test:{match-refresh}:ids:job";

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final RiotMatchApiService riot = mock(RiotMatchApiService.class);
    private final MatchRefreshConsumer consumer =
            new MatchRefreshConsumer(null, redis, null, riot, null, null, "test");

    @Test
    void firstAttemptAsksRiotAndSavesTheList() {
        when(redis.opsForValue()).thenReturn(values);
        when(riot.getMatchIdsByPuuid("P", 20, null)).thenReturn(List.of("KR_1", "KR_2", "KR_1"));

        assertThat(consumer.matchIds("job", "P")).containsExactly("KR_1", "KR_2");

        verify(values).set(KEY, "KR_1,KR_2", Duration.ofHours(1));
    }

    @Test
    void retryReusesTheListWithoutCallingRiot() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(KEY)).thenReturn("KR_1,KR_2");

        assertThat(consumer.matchIds("job", "P")).containsExactly("KR_1", "KR_2");

        verifyNoInteractions(riot);
    }

    @Test
    void emptyListIsNotSaved() {
        when(redis.opsForValue()).thenReturn(values);
        when(riot.getMatchIdsByPuuid("P", 20, null)).thenReturn(List.of());

        assertThat(consumer.matchIds("job", "P")).isEmpty();

        verify(values, never()).set(anyString(), anyString(), any(Duration.class));
    }
}
