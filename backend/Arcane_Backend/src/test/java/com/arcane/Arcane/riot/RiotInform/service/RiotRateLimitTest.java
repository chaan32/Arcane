package com.arcane.Arcane.riot.RiotInform.service;

import com.arcane.Arcane.common.Exception.Fail.TooManyRequestFail;
import com.arcane.Arcane.common.Exception.RiotAPI.CannotFoundSummoner;
import com.arcane.Arcane.common.Exception.RiotAPI.RiotInternalError;
import com.arcane.Arcane.riot.summoner.dto.SummonerDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

class RiotRateLimitTest {
    private final RiotApiService riot = new RiotApiService(mock(RiotCallBudget.class));
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(
            (RestTemplate) ReflectionTestUtils.getField(riot, "restTemplate")).build();

    @BeforeEach
    void key() {
        ReflectionTestUtils.setField(riot, "apiKey", "key1");
    }

    @Test
    void accountLookupReportsTheLimitInsteadOfAMissingSummoner() {
        respond(HttpStatus.TOO_MANY_REQUESTS);

        assertThatThrownBy(() -> riot.getSummonerInfo("Player", "KR1")).isInstanceOfSatisfying(
                TooManyRequestFail.class, limited -> assertThat(limited.getRetryAfterSeconds()).isEqualTo(7L));
    }

    @Test
    void tierLookupReportsTheLimitInsteadOfReturningNull() {
        respond(HttpStatus.TOO_MANY_REQUESTS);

        assertThatThrownBy(() -> riot.getSummonerTierInfo(SummonerDto.setInform("Player", "KR1", "P")))
                .isInstanceOf(TooManyRequestFail.class);
    }

    @Test
    void missingSummonerIsStillNotFound() {
        respond(HttpStatus.NOT_FOUND);

        assertThatThrownBy(() -> riot.getSummonerInfo("Player", "KR1")).isInstanceOf(CannotFoundSummoner.class);
    }

    @Test
    void riotOutageIsNotReportedAsAMissingSummoner() {
        respond(HttpStatus.SERVICE_UNAVAILABLE);
        assertThatThrownBy(() -> riot.getSummonerInfo("Player", "KR1")).isInstanceOf(RiotInternalError.class);
    }

    @Test
    void tierLookupReportsTheOutageInsteadOfReturningNull() {
        respond(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThatThrownBy(() -> riot.getSummonerTierInfo(SummonerDto.setInform("Player", "KR1", "P")))
                .isInstanceOf(RiotInternalError.class);
    }

    @Test
    void malformedRiotIdIsStillNotFound() {
        respond(HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> riot.getSummonerInfo("Player", "?")).isInstanceOf(CannotFoundSummoner.class);
    }

    private void respond(HttpStatus status) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "7");
        server.expect(anything()).andRespond(withStatus(status).headers(headers));
    }
}
