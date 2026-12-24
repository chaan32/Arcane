package com.arcane.Arcane.riot.RiotInform.service;

import com.arcane.Arcane.riot.RiotInform.service.RiotCallBudget.Admission;
import com.arcane.Arcane.riot.RiotInform.service.RiotCallBudget.Method;
import com.arcane.Arcane.riot.RiotInform.service.RiotCallBudget.Routing;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class RiotLedgerInterceptorTest {
    private final RiotCallBudget budget = mock(RiotCallBudget.class);
    private final RestTemplate rest = new RestTemplate(new SimpleClientHttpRequestFactory());
    private final MockRestServiceServer server;

    RiotLedgerInterceptorTest() {
        rest.getInterceptors().add(new RiotLedgerInterceptor(budget));
        server = MockRestServiceServer.bindTo(rest).build();
        when(budget.admit(any(), any(), any())).thenReturn(new Admission(true, 0));
    }

    private void get(String url, String token) {
        var headers = new HttpHeaders();
        if (token != null) headers.set("X-Riot-Token", token);
        rest.exchange(url, HttpMethod.GET, new org.springframework.http.HttpEntity<>(headers), String.class);
    }

    @Test
    void mapsEachRiotPathToItsRoutingAndMethod() {
        assertThat(RiotLedgerInterceptor.Target.of("/lol/match/v5/matches/by-puuid/p/ids"))
                .isEqualTo(new RiotLedgerInterceptor.Target(Routing.ASIA, Method.IDS));
        assertThat(RiotLedgerInterceptor.Target.of("/interactive/lol/match/v5/matches/KR_1"))
                .isEqualTo(new RiotLedgerInterceptor.Target(Routing.ASIA, Method.DETAIL));
        assertThat(RiotLedgerInterceptor.Target.of("/lol/match/v5/matches/KR_1/timeline"))
                .isEqualTo(new RiotLedgerInterceptor.Target(Routing.ASIA, Method.TIMELINE));
        assertThat(RiotLedgerInterceptor.Target.of("/riot/account/v1/accounts/by-puuid/p"))
                .isEqualTo(new RiotLedgerInterceptor.Target(Routing.ASIA, Method.ACCOUNT));
        assertThat(RiotLedgerInterceptor.Target.of("/lol/summoner/v4/summoners/by-puuid/p"))
                .isEqualTo(new RiotLedgerInterceptor.Target(Routing.KR, Method.SUMMONER));
        assertThat(RiotLedgerInterceptor.Target.of("/lol/league/v4/entries/by-puuid/p"))
                .isEqualTo(new RiotLedgerInterceptor.Target(Routing.KR, Method.LEAGUE));
        assertThat(RiotLedgerInterceptor.Target.of("/lol/champion-mastery/v4/champion-masteries/by-puuid/p"))
                .isEqualTo(new RiotLedgerInterceptor.Target(Routing.KR, Method.MASTERY));
        assertThat(RiotLedgerInterceptor.Target.of("/cdn/16.1.1/data/ko_KR/champion.json")).isNull();
    }

    @Test
    void reservesBeforeTheCallAndPassesItThrough() {
        server.expect(requestTo("https://kr.api.riotgames.com/lol/summoner/v4/summoners/by-puuid/p"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        get("https://kr.api.riotgames.com/lol/summoner/v4/summoners/by-puuid/p", "key");
        verify(budget).admit(Routing.KR, Method.SUMMONER, "key");
        server.verify();
    }

    @Test
    void aFullLedgerLooksLikeAnApplicationLimit() {
        when(budget.admit(any(), any(), any())).thenReturn(new Admission(false, 2300));
        assertThatThrownBy(() -> get("https://asia.api.riotgames.com/lol/match/v5/matches/by-puuid/p/ids", "key"))
                .isInstanceOfSatisfying(HttpClientErrorException.TooManyRequests.class, e -> {
                    assertThat(e.getResponseHeaders().getFirst("Retry-After")).isEqualTo("3");
                    assertThat(e.getResponseHeaders().getFirst("X-Rate-Limit-Type")).isEqualTo("application");
                });
        server.verify();
    }

    @Test
    void aLabelledRiot429IsWrittenBack() {
        var headers = new HttpHeaders();
        headers.set("X-Rate-Limit-Type", "method");
        headers.set("Retry-After", "7");
        server.expect(requestTo("https://asia.api.riotgames.com/lol/match/v5/matches/KR_1"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).headers(headers));
        assertThatThrownBy(() -> get("https://asia.api.riotgames.com/lol/match/v5/matches/KR_1", "key"))
                .isInstanceOf(HttpClientErrorException.TooManyRequests.class);
        verify(budget).markLimited(Routing.ASIA, Method.DETAIL, "key", "method", 7L);
    }

    @Test
    void aBare429FromAProxyIsNotRecorded() {
        server.expect(requestTo("http://match-gateway:8090/interactive/lol/match/v5/matches/KR_1"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "1"));
        assertThatThrownBy(() -> get("http://match-gateway:8090/interactive/lol/match/v5/matches/KR_1", "key"))
                .isInstanceOf(HttpClientErrorException.TooManyRequests.class);
        verify(budget, never()).markLimited(any(), any(), any(), any(), anyLong());
    }

    @Test
    void requestsWithoutRiotTokenOrPathAreLeftAlone() {
        server.expect(requestTo("https://ddragon.leagueoflegends.com/api/versions.json"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://kr.api.riotgames.com/lol/league/v4/entries/by-puuid/p"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        get("https://ddragon.leagueoflegends.com/api/versions.json", "key");
        get("https://kr.api.riotgames.com/lol/league/v4/entries/by-puuid/p", null);
        verify(budget, never()).admit(any(), any(), eq("key"));
    }

    private void getSelected(String url) {
        var headers = new HttpHeaders();
        headers.set("X-Riot-Token", "key1");
        headers.set("X-Riot-Token-2", "key2");
        rest.exchange(url, HttpMethod.GET, new org.springframework.http.HttpEntity<>(headers), String.class);
    }

    @Test
    void aGatewaySelectedRequestIsNotReservedButItsUsageIsRecordedForTheSlotUsed() {
        var response = new HttpHeaders();
        response.set("X-Arcane-Key-Slot", "2");
        server.expect(requestTo("http://match-gateway:8090/interactive/lol/match/v5/matches/by-puuid/p/ids"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON).headers(response));
        getSelected("http://match-gateway:8090/interactive/lol/match/v5/matches/by-puuid/p/ids");
        verify(budget, never()).admit(any(), any(), any());
        verify(budget).record(Routing.ASIA, "key2");
    }

    @Test
    void aGatewaySelectedRequestWithoutASlotCountsAgainstKeyOne() {
        server.expect(requestTo("http://match-gateway:8090/interactive/lol/match/v5/matches/by-puuid/p/ids"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        getSelected("http://match-gateway:8090/interactive/lol/match/v5/matches/by-puuid/p/ids");
        verify(budget).record(Routing.ASIA, "key1");
    }

    @Test
    void aReservationMadeByTheGatewayIsNotRecordedAgain() {
        var response = new HttpHeaders();
        response.set("X-Arcane-Key-Slot", "2");
        response.set("X-Arcane-Key-Reserved", "1");
        server.expect(requestTo("http://match-gateway:8090/interactive/lol/match/v5/matches/by-puuid/p/ids"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON).headers(response));
        getSelected("http://match-gateway:8090/interactive/lol/match/v5/matches/by-puuid/p/ids");
        verify(budget, never()).record(any(), any());
    }
}
