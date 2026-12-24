package com.arcane.worker.kafka.config;

import com.arcane.worker.kafka.consumer.WorkerJobFailure;
import com.arcane.worker.kafka.consumer.WorkerResourceExhausted;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.util.Map;

@Configuration(proxyBeanMethods = false)
class WorkerKafkaRecovery {
    @Bean
    NewTopic matchRefreshDeadLetterTopic(
            @Value("${arcane.kafka.topics.match-refresh-requested:arcane.match.refresh.requested}") String requestTopic
    ) {
        return TopicBuilder.name(requestTopic + ".dlt").partitions(1).replicas(1).build();
    }

    @Bean
    DefaultErrorHandler workerKafkaErrorHandler(
            ProducerFactory<String, Object> producer,
            @Value("${arcane.kafka.topics.ranking-update-requested}") String ranking,
            @Value("${arcane.kafka.topics.ranking-update-dlt}") String rankingDlt,
            @Value("${arcane.kafka.topics.dataset-collect-requested}") String data,
            @Value("${arcane.kafka.topics.dataset-collect-dlt}") String dataDlt,
            @Value("${arcane.kafka.topics.champion-analysis-requested}") String analysis,
            @Value("${arcane.kafka.topics.champion-analysis-dlt}") String analysisDlt,
            @Value("${arcane.kafka.topics.game-data-sync-requested}") String sync,
            @Value("${arcane.kafka.topics.game-data-sync-dlt}") String syncDlt
    ) {
        var topics = Map.of(ranking, rankingDlt, data, dataDlt, analysis, analysisDlt, sync, syncDlt);
        var rawTemplate = new KafkaTemplate<>(producer, Map.of(
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
        var dlt = new DeadLetterPublishingRecoverer(rawTemplate,
                (record, failure) -> new TopicPartition(topics.getOrDefault(record.topic(), record.topic() + ".dlt"), -1));
        dlt.setFailIfSendResultIsError(true);
        var handler = new DefaultErrorHandler((record, failure) -> {
            dlt.accept(record, failure);
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof WorkerJobFailure jobFailure) {
                    jobFailure.notifyFailure();
                    break;
                }
            }
        }, new FixedBackOff(1000, 2));
        handler.addNotRetryableExceptions(JsonProcessingException.class, IllegalArgumentException.class, WorkerResourceExhausted.class);
        handler.setCommitRecovered(true);
        return handler;
    }
}
