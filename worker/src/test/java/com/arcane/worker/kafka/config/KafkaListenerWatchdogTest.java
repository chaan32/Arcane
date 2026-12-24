package com.arcane.worker.kafka.config;

import org.junit.jupiter.api.Test;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class KafkaListenerWatchdogTest {
    private final KafkaListenerEndpointRegistry registry = mock(KafkaListenerEndpointRegistry.class);
    private final MessageListenerContainer running = mock(MessageListenerContainer.class);
    private final MessageListenerContainer stopped = mock(MessageListenerContainer.class);

    @Test
    void restartsOnlyStoppedListeners() {
        when(running.isRunning()).thenReturn(true);
        when(stopped.isRunning()).thenReturn(false);
        when(registry.getListenerContainers()).thenReturn(List.of(running, stopped));

        assertThat(new KafkaListenerWatchdog(registry, true).restartStoppedListeners()).isEqualTo(1);

        verify(stopped).start();
        verify(running, never()).start();
    }

    @Test
    void keepsGoingWhenOneListenerFailsToRestart() {
        var broken = mock(MessageListenerContainer.class);
        doThrow(new IllegalStateException("boom")).when(broken).start();
        when(registry.getListenerContainers()).thenReturn(List.of(broken, stopped));

        assertThat(new KafkaListenerWatchdog(registry, true).restartStoppedListeners()).isEqualTo(1);

        verify(stopped).start();
    }

    @Test
    void doesNothingWhenListenersAreNotMeantToAutoStart() {
        when(registry.getListenerContainers()).thenReturn(List.of(stopped));

        assertThat(new KafkaListenerWatchdog(registry, false).restartStoppedListeners()).isZero();

        verify(stopped, never()).start();
    }
}
