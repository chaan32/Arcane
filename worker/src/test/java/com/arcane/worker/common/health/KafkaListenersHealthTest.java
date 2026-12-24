package com.arcane.worker.common.health;

import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Status;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class KafkaListenersHealthTest {
    @Test
    void reportsStoppedListenersByName() {
        var registry = mock(KafkaListenerEndpointRegistry.class);
        var running = mock(MessageListenerContainer.class);
        var stopped = mock(MessageListenerContainer.class);
        when(running.isRunning()).thenReturn(true);
        when(running.getListenerId()).thenReturn("rankingListener");
        when(stopped.getListenerId()).thenReturn("analysisListener");
        when(registry.getListenerContainers()).thenReturn(List.of(running, stopped));
        var indicator = new KafkaListenersHealth(registry);

        var health = indicator.health();
        assertThat(health.getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
        assertThat(health.getDetails()).containsEntry("stopped", List.of("analysisListener"));

        when(stopped.isRunning()).thenReturn(true);
        assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
    }
}
