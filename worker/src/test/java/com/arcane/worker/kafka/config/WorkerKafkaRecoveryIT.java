package com.arcane.worker.kafka.config;
import com.arcane.worker.gamedata.service.GameDataSyncService;
import com.arcane.worker.kafka.consumer.GameDataSyncConsumer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.test.util.ReflectionTestUtils;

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
class WorkerKafkaRecoveryIT {
    @Test
    void actualWorkerRetriesPublishesFailureAfterDltAndProcessesNextJob() throws Exception {
        String bootstrap = System.getenv("ARCANE_TEST_KAFKA");
        String topic = "arcane.verify.worker." + UUID.randomUUID();
        String dlt = topic + ".dlt", completed = topic + ".completed", failed = topic + ".failed", group = topic + ".consumer";
        var topics = List.of(topic, dlt, completed, failed);
        var props = new HashMap<String, Object>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
        var producer = new DefaultKafkaProducerFactory<String, Object>(props);
        var template = new KafkaTemplate<String, Object>(producer);
        var raw = new KafkaTemplate<>(producer, Map.of(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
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
        var service = mock(GameDataSyncService.class);
        when(service.syncLatestGameData()).thenThrow(new IllegalStateException("fixture upstream unavailable"))
                .thenThrow(new IllegalStateException("fixture upstream unavailable"))
                .thenThrow(new IllegalStateException("fixture upstream unavailable"))
                .thenReturn(new GameDataSyncService.SyncResult("fixture", 10, 20, 3, 4));
        var mapper = new ObjectMapper().findAndRegisterModules();
        var listener = new GameDataSyncConsumer(mapper, template, service);
        ReflectionTestUtils.setField(listener, "completedTopic", completed);
        ReflectionTestUtils.setField(listener, "failedTopic", failed);
        containerProps.setMessageListener((AcknowledgingMessageListener<String, String>) (record, ack) -> {
            try { listener.consumeGameDataSync(record.value(), ack); }
            catch (Exception e) { throw new IllegalStateException(e); }
        });
        var container = new KafkaMessageListenerContainer<>(new DefaultKafkaConsumerFactory<String, String>(consumerProps), containerProps);
        container.setCommonErrorHandler(new WorkerKafkaRecovery().workerKafkaErrorHandler(producer,
                topic + ".ranking", dlt, topic + ".data", dlt, topic + ".analysis", dlt, topic, dlt));
        var sinkProps = new HashMap<>(consumerProps);
        sinkProps.put(ConsumerConfig.GROUP_ID_CONFIG, topic + ".observer");
        try (var admin = AdminClient.create(Map.of("bootstrap.servers", bootstrap));
             var sink = new KafkaConsumer<String, String>(sinkProps)) {
            admin.createTopics(topics.stream().map(t -> new NewTopic(t, 1, (short) 1)).toList()).all().get(10, TimeUnit.SECONDS);
            try {
                var observed = List.of(new TopicPartition(dlt, 0), new TopicPartition(completed, 0), new TopicPartition(failed, 0));
                sink.assign(observed); sink.seekToBeginning(observed);
                container.start();
                String bad = "{\"jobId\":\"bad\",\"traceId\":\"fixture\",\"requestedBy\":1}";
                raw.send(topic, "bad", bad).get(10, TimeUnit.SECONDS);
                raw.send(topic, "good", "{\"jobId\":\"good\",\"traceId\":\"fixture\",\"requestedBy\":1}").get(10, TimeUnit.SECONDS);
                var results = new ArrayList<ConsumerRecord<String, String>>();
                await().atMost(Duration.ofSeconds(25)).until(() -> {
                    sink.poll(Duration.ofMillis(200)).forEach(results::add);
                    return results.size() >= 3;
                });
                assertThat(results).hasSize(3);
                assertThat(results.stream().filter(it -> it.topic().equals(dlt)).findFirst().orElseThrow().value()).isEqualTo(bad);
                var failure = results.stream().filter(it -> it.topic().equals(failed)).findFirst().orElseThrow();
                assertThat(mapper.readTree(failure.value()).path("jobId").asText()).isEqualTo("bad");
                var success = results.stream().filter(it -> it.topic().equals(completed)).findFirst().orElseThrow();
                assertThat(mapper.readTree(success.value()).path("jobId").asText()).isEqualTo("good");
                assertThat(mapper.readTree(success.value()).path("championCount").asInt()).isEqualTo(10);
                verify(service, times(4)).syncLatestGameData();
                await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(
                        admin.listConsumerGroupOffsets(group).partitionsToOffsetAndMetadata().get(5, TimeUnit.SECONDS)
                                .get(new TopicPartition(topic, 0)).offset()).isEqualTo(2L));
            } finally {
                container.stop(); raw.destroy(); template.destroy(); producer.destroy();
                admin.deleteTopics(topics).all().get(10, TimeUnit.SECONDS);
                admin.deleteConsumerGroups(List.of(group)).all().get(10, TimeUnit.SECONDS);
            }
        }
    }
}
