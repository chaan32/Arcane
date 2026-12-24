package com.arcane.Arcane.common.Kafka.config;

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
public class KafkaResultRecovery {
    @Bean
    NewTopic apiResultDeadLetterTopic(@Value("${arcane.kafka.topics.api-results-dlt:arcane.api.results.dlt}") String topic) {
        return TopicBuilder.name(topic).partitions(1).replicas(1).build();
    }

    @Bean
    DefaultErrorHandler apiKafkaErrorHandler(ProducerFactory<Object, Object> producer,
            @Value("${arcane.kafka.topics.api-results-dlt:arcane.api.results.dlt}") String topic) {
        var rawTemplate = new KafkaTemplate<>(producer,
                Map.of(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
        var recoverer = new DeadLetterPublishingRecoverer(rawTemplate,
                (record, failure) -> new TopicPartition(topic, -1));
        recoverer.setFailIfSendResultIsError(true);
        var handler = new DefaultErrorHandler(recoverer, new FixedBackOff(1000, 2));
        handler.addNotRetryableExceptions(JsonProcessingException.class, IllegalArgumentException.class);
        handler.setCommitRecovered(true);
        return handler;
    }
}
