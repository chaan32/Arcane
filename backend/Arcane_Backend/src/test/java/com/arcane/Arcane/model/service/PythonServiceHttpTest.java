package com.arcane.Arcane.model.service;

import com.arcane.Arcane.common.Kafka.service.AiScoreKafkaGateway;
import com.arcane.Arcane.riot.Match.dto.InfoDto;
import com.arcane.Arcane.riot.Match.dto.ParticipantDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class PythonServiceHttpTest {
    private static final String BASE_URL = "http://ai.local";
    private static final InfoDto MATCH = new InfoDto();
    private MockRestServiceServer server;
    private PythonService service;

    @BeforeEach
    void setUp() {
        RestTemplate http = new RestTemplate();
        server = MockRestServiceServer.bindTo(http).build();
        service = new PythonService(http, mock(AiScoreKafkaGateway.class));
        ReflectionTestUtils.setField(service, "fastApiUrl", BASE_URL);
        ReflectionTestUtils.setField(service, "transport", "http");
    }

    @Test
    void sendsTenParticipantsInOneRequestAndRestoresRequestOrder() {
        List<ParticipantDto> participants = IntStream.range(0, 10)
                .mapToObj(index -> participant(86 + index)).toList();
        String scores = "[" + String.join(",", IntStream.range(0, 10)
                .mapToObj(index -> "{\"itemId\":\"" + (9 - index) + "\",\"score\":" + (59 - index) + "}")
                .toList()) + "]";

        server.expect(requestTo(BASE_URL + "/predict/batch")).andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.items.length()").value(10))
                .andExpect(jsonPath("$.items[0].itemId").value("0"))
                .andExpect(jsonPath("$.items[0].features.champion_id").value(86))
                .andExpect(jsonPath("$.items[9].features.champion_id").value(95))
                .andRespond(withSuccess(scores, MediaType.APPLICATION_JSON));

        assertThat(service.predictScores(MATCH, participants))
                .containsExactly(50, 51, 52, 53, 54, 55, 56, 57, 58, 59);
        server.verify();
    }

    @Test
    void usesSingleRequestsWhenOlderServerHasNoBatchRoute() {
        server.expect(requestTo(BASE_URL + "/predict/batch")).andRespond(withResourceNotFound());
        server.expect(requestTo(BASE_URL + "/predict"))
                .andExpect(jsonPath("$.features.champion_id").value(86))
                .andRespond(withSuccess("72.5", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE_URL + "/predict"))
                .andExpect(jsonPath("$.features.champion_id").value(25))
                .andRespond(withSuccess("64.3", MediaType.APPLICATION_JSON));

        assertThat(service.predictScores(MATCH, List.of(participant(86), participant(25))))
                .containsExactly(73, 64);
        server.verify();
    }

    @Test
    void fallsBackToLocalScoresWithoutRepeatingCallsOnServerError() {
        server.expect(requestTo(BASE_URL + "/predict/batch")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThat(service.predictScores(MATCH, List.of(participant(86), participant(25))))
                .containsExactly(28, 28);
        server.verify();
    }

    @Test
    void rejectsDuplicateResponseIds() {
        server.expect(requestTo(BASE_URL + "/predict/batch"))
                .andRespond(withSuccess("""
                        [{"itemId":"0","score":99.0},{"itemId":"0","score":98.0}]
                        """, MediaType.APPLICATION_JSON));

        assertThat(service.predictScores(MATCH, List.of(participant(86), participant(25))))
                .containsExactly(28, 28);
        server.verify();
    }

    private static ParticipantDto participant(long championId) {
        ParticipantDto participant = new ParticipantDto();
        participant.setChampionId(championId);
        participant.setWin(true);
        return participant;
    }
}
