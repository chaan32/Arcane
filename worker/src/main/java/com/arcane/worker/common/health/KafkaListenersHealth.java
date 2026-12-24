package com.arcane.worker.common.health;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** 멈춘 Kafka 리스너가 있으면 OUT_OF_SERVICE로 알린다. 감시 작업(KafkaListenerWatchdog)이 다시 시작하기 전까지 보인다. */
@Component("kafkaListeners")
public class KafkaListenersHealth implements HealthIndicator {
    private final KafkaListenerEndpointRegistry registry;

    public KafkaListenersHealth(KafkaListenerEndpointRegistry registry) {
        this.registry = registry;
    }

    @Override
    public Health health() {
        List<String> stopped = new ArrayList<>();
        int total = 0;
        for (MessageListenerContainer container : registry.getListenerContainers()) {
            total++;
            if (!container.isRunning()) {
                stopped.add(String.valueOf(container.getListenerId()));
            }
        }
        var builder = stopped.isEmpty() ? Health.up() : Health.outOfService().withDetail("stopped", stopped);
        return builder.withDetail("listeners", total).build();
    }
}
