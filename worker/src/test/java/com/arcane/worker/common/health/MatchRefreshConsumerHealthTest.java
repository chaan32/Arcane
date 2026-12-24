package com.arcane.worker.common.health;

import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Status;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MatchRefreshConsumerHealthTest {
    @Test
    void reportsTransitionsWhenListenerStopsOrLosesItsPartition() {
        var registry = mock(KafkaListenerEndpointRegistry.class);
        var listener = mock(MessageListenerContainer.class);
        when(registry.getListenerContainer(MatchRefreshConsumerHealth.LISTENER_ID)).thenReturn(listener);
        var indicator = new MatchRefreshConsumerHealth(registry);

        assertThat(indicator.health().getDetails()).containsEntry("reason", "LISTENER_STOPPED");
        when(listener.isRunning()).thenReturn(true);
        when(listener.getAssignedPartitions()).thenReturn(List.of());
        assertThat(indicator.health().getDetails()).containsEntry("reason", "WAITING_FOR_PARTITION");

        when(listener.getAssignedPartitions()).thenReturn(List.of(new TopicPartition("match-refresh", 0)));
        assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);

        when(listener.isRunning()).thenReturn(false);
        assertThat(indicator.health().getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
    }
}
