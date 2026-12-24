package com.arcane.Arcane.riot.RiotInform.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class RiotSelectingMatchIdsTest {
    private final RiotApiService riot = new RiotApiService(mock(RiotCallBudget.class));
    private final MockRestServiceServer server;

    RiotSelectingMatchIdsTest() {
        ReflectionTestUtils.setField(riot, "apiKey", "key1");
        ReflectionTestUtils.setField(riot, "secondApiKey", "key2");
        ReflectionTestUtils.setField(riot, "matchFailoverEnabled", true);
        ReflectionTestUtils.setField(riot, "gatewayKeySelection", true);
        ReflectionTestUtils.setField(riot, "matchBaseUrl", "http://gateway/interactive");
        server = MockRestServiceServer.bindTo((RestTemplate) ReflectionTestUtils.getField(riot, "restTemplate")).build();
    }

    @Test
    void sendsBothKeysAndTheSecondPuuidAndReadsTheSlotBack() throws Exception {
        var response = new HttpHeaders();
        response.set("X-Arcane-Key-Slot", "2");
        server.expect(requestTo("http://gateway/interactive/lol/match/v5/matches/by-puuid/P1/ids?start=20&count=20"))
                .andExpect(header("X-Riot-Token", "key1"))
                .andExpect(header("X-Riot-Token-2", "key2"))
                .andExpect(header("X-Arcane-Alt-Puuid", "P2"))
                .andRespond(withSuccess("[\"KR_1\"]", MediaType.APPLICATION_JSON).headers(response));

        var selected = riot.getSummonerMatchesSelecting("P1", "P2", 1);

        assertThat(selected.ids()).containsExactly("KR_1");
        assertThat(selected.slot()).isEqualTo(2);
        server.verify();
    }

    @Test
    void selectionNeedsTheFlagAndASecondKey() {
        assertThat(riot.supportsGatewayKeySelection()).isTrue();
        ReflectionTestUtils.setField(riot, "gatewayKeySelection", false);
        assertThat(riot.supportsGatewayKeySelection()).isFalse();
    }
}
