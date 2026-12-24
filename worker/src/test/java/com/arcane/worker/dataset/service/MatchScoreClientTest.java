package com.arcane.worker.dataset.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class MatchScoreClientTest {
    private final ObjectMapper json = new ObjectMapper();
    private final RestTemplate http = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.createServer(http);
    private final MatchScoreClient client = new MatchScoreClient(http, "http://ai");
    @Test void preservesIdentityAndRealZeroInReorderedBatch() throws Exception {
        server.expect(requestTo("http://ai/predict/batch"))
            .andExpect(header("X-Require-Model", "true"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("[{\"itemId\":\"1\",\"score\":0},{\"itemId\":\"0\",\"score\":61.6}]", MediaType.APPLICATION_JSON));
        assertThat(client.predict(json.readTree("{}"),json.readTree("[{},{}]"))).containsExactly(62,0);
        server.verify();
    }
    @Test void unavailableModelLeavesScoresPending() throws Exception {
        server.expect(requestTo("http://ai/predict/batch")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(client.predict(json.readTree("{}"),json.readTree("[{},{}]"))).containsExactly(null,null);
    }
    @Test void rejectsIncompleteOrInvalidBatchWithoutPartialScores() throws Exception {
        for (String response : new String[]{"[]", "[{\"itemId\":\"0\",\"score\":101}]", "[{\"itemId\":\"9\",\"score\":61}]", "[{\"itemId\":\"0\",\"score\":\"61\"}]"}) {
            server.reset(); server.expect(requestTo("http://ai/predict/batch")).andRespond(withSuccess(response,MediaType.APPLICATION_JSON));
            assertThat(client.predict(json.readTree("{}"),json.readTree("[{}]"))).containsExactly((Integer)null);
        }
    }
    @Test void rejectsDuplicateIds() throws Exception {
        server.expect(requestTo("http://ai/predict/batch")).andRespond(withSuccess("[{\"itemId\":\"0\",\"score\":61},{\"itemId\":\"0\",\"score\":62}]",MediaType.APPLICATION_JSON));
        assertThat(client.predict(json.readTree("{}"),json.readTree("[{},{}]"))).containsExactly(null,null);
    }
    @Test void usesTrainingFeatureUnitsAndCombinedCs() throws Exception {
        var f=MatchScoreClient.features(json.readTree("{\"gameDuration\":1480,\"gameEndTimestamp\":123456789,\"queueId\":420}"),json.readTree("{\"kills\":6,\"deaths\":5,\"assists\":10,\"totalMinionsKilled\":20,\"neutralMinionsKilled\":96,\"wardsKilled\":3,\"win\":true}"));
        assertThat(f).containsEntry("game_duration",1480L).containsEntry("total_minion_kills",116).containsEntry("ward_killed",3L).containsEntry("kda",3.2).containsEntry("win",true);
        assertThat(f).hasSize(38);
    }
}
