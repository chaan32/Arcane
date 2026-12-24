package com.arcane.worker.common.health;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.stereotype.Component;

@Component("matchRefresh")
public class MatchRefreshConsumerHealth implements HealthIndicator {
    public static final String LISTENER_ID = "matchRefreshListener";
    private final KafkaListenerEndpointRegistry registry;

    public MatchRefreshConsumerHealth(KafkaListenerEndpointRegistry registry) {
        this.registry = registry;
    }

    @Override
    public Health health() {
        MessageListenerContainer listener = registry.getListenerContainer(LISTENER_ID);
        if (listener == null || !listener.isRunning()) {
            return Health.outOfService().withDetail("reason", "LISTENER_STOPPED").build();
        }
        var partitions = listener.getAssignedPartitions();
        if (partitions == null || partitions.isEmpty()) {
            return Health.outOfService().withDetail("reason", "WAITING_FOR_PARTITION").build();
        }
        return Health.up().build();
    }
}
