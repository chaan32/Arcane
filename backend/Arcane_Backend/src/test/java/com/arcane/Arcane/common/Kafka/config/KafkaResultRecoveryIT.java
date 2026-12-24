package com.arcane.Arcane.common.Kafka.config;
import com.arcane.Arcane.common.Kafka.consumer.GameDataSyncEventConsumer;
import com.arcane.Arcane.common.Kafka.dto.GameDataSyncCompletedEvent;
import com.arcane.Arcane.common.Kafka.service.GameDataSyncJobStatusService;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.apache.kafka.clients.admin.*;
import org.apache.kafka.clients.consumer.*;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.kafka.core.*;
import org.springframework.kafka.listener.*;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.support.serializer.JsonSerializer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "ARCANE_TEST_KAFKA", matches = "127\\.0\\.0\\.1:[0-9]+")
class KafkaResultRecoveryIT {
    @Test
    void failedResultRetriesThenPreservesRawPayloadAndContinues() throws Exception {
        String bootstrap = System.getenv("ARCANE_TEST_KAFKA");
        String topic = "arcane.verify.api." + UUID.randomUUID();
        String dlt = topic + ".dlt";
        String group = topic + ".consumer";
        var props = new HashMap<String, Object>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
        var producer = new DefaultKafkaProducerFactory<Object, Object>(props);
        var template = new KafkaTemplate<>(producer, Map.of(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
        var consumerProps = new HashMap<String, Object>();
        consumerProps.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
        consumerProps.put(ConsumerConfig.GROUP_ID_CONFIG, group);
        consumerProps.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        consumerProps.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        var containerProps = new ContainerProperties(topic);
        containerProps.setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
        containerProps.setPollTimeout(100);
        var statuses = mock(GameDataSyncJobStatusService.class);
        doThrow(new IllegalStateException("fixture status store unavailable"))
                .when(statuses).markCompleted(argThat(e -> e != null && "bad".equals(e.jobId())));
        var listener = new GameDataSyncEventConsumer(new ObjectMapper(), statuses);
        containerProps.setMessageListener((AcknowledgingMessageListener<String, String>)
                (record, ack) -> listener.consumeCompleted(record.value(), ack));
        var container = new KafkaMessageListenerContainer<>(new DefaultKafkaConsumerFactory<String, String>(consumerProps), containerProps);
        container.setCommonErrorHandler(new KafkaResultRecovery().apiKafkaErrorHandler(producer, dlt));
        var sinkProps = new HashMap<>(consumerProps);
        sinkProps.put(ConsumerConfig.GROUP_ID_CONFIG, topic + ".observer");
        try (var admin = AdminClient.create(Map.of("bootstrap.servers", bootstrap));
             var sink = new KafkaConsumer<String, String>(sinkProps)) {
            admin.createTopics(List.of(new NewTopic(topic, 1, (short) 1), new NewTopic(dlt, 1, (short) 1))).all().get(10, TimeUnit.SECONDS);
            try {
                container.start();
                sink.assign(List.of(new TopicPartition(dlt, 0)));
                sink.seekToBeginning(List.of(new TopicPartition(dlt, 0)));
                String bad = "{\"jobId\":\"bad\",\"version\":\"fixture\"}";
                template.send(topic, "bad", bad).get(10, TimeUnit.SECONDS);
                template.send(topic, "good", "{\"jobId\":\"good\",\"version\":\"fixture\"}").get(10, TimeUnit.SECONDS);
                var failures = new ArrayList<ConsumerRecord<String, String>>();
                await().atMost(Duration.ofSeconds(20)).until(() -> {
                    sink.poll(Duration.ofMillis(200)).forEach(failures::add);
                    return !failures.isEmpty();
                });
                assertThat(failures).hasSize(1);
                assertThat(failures.getFirst().value()).isEqualTo(bad);
                assertThat(new String(failures.getFirst().headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_TOPIC).value(), StandardCharsets.UTF_8)).isEqualTo(topic);
                await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
                    verify(statuses, times(3)).markCompleted(argThat(e -> e != null && "bad".equals(e.jobId())));
                    verify(statuses).markCompleted(argThat(e -> e != null && "good".equals(e.jobId())));
                    assertThat(admin.listConsumerGroupOffsets(group).partitionsToOffsetAndMetadata().get(5, TimeUnit.SECONDS)
                            .get(new TopicPartition(topic, 0)).offset()).isEqualTo(2L);
                });
            } finally {
                container.stop();
                template.destroy(); producer.destroy();
                admin.deleteTopics(List.of(topic, dlt)).all().get(10, TimeUnit.SECONDS);
                admin.deleteConsumerGroups(List.of(group)).all().get(10, TimeUnit.SECONDS);
            }
        }
    }
}
