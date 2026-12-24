package com.arcane.worker.kafka.consumer;

import com.arcane.worker.analysis.service.ChampionAnalysisService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ChampionAnalysisConsumerOomTest {
    @Test
    @SuppressWarnings("unchecked")
    void turnsOutOfMemoryIntoANonRetryableFailureAndPublishesIt() throws Exception {
        var service = mock(ChampionAnalysisService.class);
        var kafka = mock(KafkaTemplate.class);
        when(kafka.send(anyString(), anyString(), any())).thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        when(service.analyze(any(), any())).thenThrow(new OutOfMemoryError("Java heap space"));
        var consumer = new ChampionAnalysisConsumer(new ObjectMapper().findAndRegisterModules(), kafka, service);
        ReflectionTestUtils.setField(consumer, "completedTopic", "completed");
        ReflectionTestUtils.setField(consumer, "progressTopic", "progress");
        ReflectionTestUtils.setField(consumer, "failedTopic", "failed");
        String message = "{\"jobId\":\"job-1\",\"traceId\":\"t-1\",\"queueId\":420,\"sourceCollection\":\"riot_match_participant_raw\"}";

        var thrown = org.junit.jupiter.api.Assertions.assertThrows(WorkerResourceExhausted.class,
                () -> consumer.consumeChampionAnalysis(message, mock(Acknowledgment.class)));
        thrown.notifyFailure();

        assertThat(thrown).isInstanceOf(WorkerJobFailure.class);
        assertThat(thrown.getCause()).hasMessageContaining("메모리");
        verify(kafka).send(eq("failed"), eq("job-1"), any());
    }

    @Test
    void rethrowsOutOfMemoryWhenTheRequestCouldNotBeRead() {
        var service = mock(ChampionAnalysisService.class);
        var mapper = mock(ObjectMapper.class);
        var consumer = new ChampionAnalysisConsumer(mapper, mock(KafkaTemplate.class), service);

        assertThatThrownBy(() -> {
            when(mapper.readValue(anyString(), eq(com.arcane.worker.kafka.event.dto.ChampionAnalysisRequestedEvent.class)))
                    .thenThrow(new OutOfMemoryError("early"));
            consumer.consumeChampionAnalysis("x", mock(Acknowledgment.class));
        }).isInstanceOf(OutOfMemoryError.class);
    }
}
