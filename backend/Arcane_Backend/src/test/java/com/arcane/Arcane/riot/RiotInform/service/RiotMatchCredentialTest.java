package com.arcane.Arcane.riot.RiotInform.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class RiotMatchCredentialTest {
    @Test
    void sendsTheSelectedCredentialWithTheMatchingPuuid() throws Exception {
        RiotApiService riot = new RiotApiService(org.mockito.Mockito.mock(com.arcane.Arcane.riot.RiotInform.service.RiotCallBudget.class));
        ReflectionTestUtils.setField(riot, "apiKey", "test-key-one");
        ReflectionTestUtils.setField(riot, "secondApiKey", "test-key-two");
        RestTemplate client = (RestTemplate) ReflectionTestUtils.getField(riot, "restTemplate");
        MockRestServiceServer server = MockRestServiceServer.bindTo(client).build();
        String endpoint = "https://asia.api.riotgames.com/lol/match/v5/matches/by-puuid/";
        server.expect(requestTo(endpoint + "AAA/ids?start=0&count=20"))
                .andExpect(header("X-Riot-Token", "test-key-one"))
                .andRespond(withSuccess("[\"KR_100\"]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(endpoint + "BBB/ids?start=0&count=20"))
                .andExpect(header("X-Riot-Token", "test-key-two"))
                .andRespond(withSuccess("[\"KR_100\"]", MediaType.APPLICATION_JSON));

        assertThat(riot.getSummonerMatches("AAA", 1)).containsExactly("KR_100");
        assertThat(riot.getSummonerMatches("BBB", 1, 2)).containsExactly("KR_100");
        server.verify();
    }
}
