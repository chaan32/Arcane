package com.arcane.worker.kafka.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Kafka 리스너 컨테이너가 Error(예: OutOfMemoryError)로 멈추면 Spring은 다시 시작하지 않는다.
 * 그러면 요청이 Kafka에 쌓이기만 하고 아무도 처리하지 않으므로, 멈춘 컨테이너를 주기적으로 다시 시작한다.
 */
@Slf4j
@Component
public class KafkaListenerWatchdog {
    private final KafkaListenerEndpointRegistry registry;
    private final boolean autoStartup;

    public KafkaListenerWatchdog(
            KafkaListenerEndpointRegistry registry,
            @Value("${spring.kafka.listener.auto-startup:true}") boolean autoStartup
    ) {
        this.registry = registry;
        this.autoStartup = autoStartup;
    }

    @Scheduled(fixedDelayString = "${ARCANE_KAFKA_WATCHDOG_INTERVAL_MS:30000}", initialDelayString = "${ARCANE_KAFKA_WATCHDOG_INTERVAL_MS:30000}")
    public int restartStoppedListeners() {
        if (!autoStartup) {
            return 0;
        }
        int restarted = 0;
        for (MessageListenerContainer container : registry.getListenerContainers()) {
            if (container.isRunning()) {
                continue;
            }
            try {
                container.start();
                restarted++;
                log.warn("[WORKER][Kafka 리스너 감시] 멈춘 리스너를 다시 시작했습니다. listenerId={} | groupId={}",
                        container.getListenerId(), container.getGroupId());
            } catch (RuntimeException failure) {
                log.error("[WORKER][Kafka 리스너 감시] 리스너를 다시 시작하지 못했습니다. listenerId={} | reason={}",
                        container.getListenerId(), failure.toString());
            }
        }
        return restarted;
    }
}
