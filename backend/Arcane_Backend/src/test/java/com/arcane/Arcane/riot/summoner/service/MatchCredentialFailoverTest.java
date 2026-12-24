package com.arcane.Arcane.riot.summoner.service;

import com.arcane.Arcane.common.Exception.Fail.TooManyRequestFail;
import com.arcane.Arcane.model.service.PythonService;
import com.arcane.Arcane.riot.Data.Champion.ChampionService;
import com.arcane.Arcane.riot.Data.Champion.repository.ChampionRepository;
import com.arcane.Arcane.riot.Match.mongo.MatchRawMongoService;
import com.arcane.Arcane.riot.Match.service.MatchService;
import com.arcane.Arcane.riot.RiotInform.service.RiotApiService;
import com.arcane.Arcane.riot.summoner.domain.Summoner;
import com.arcane.Arcane.riot.summoner.repository.SummonerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class MatchCredentialFailoverTest {
    private static final String MATCH_IDS = "https://asia.api.riotgames.com/lol/match/v5/matches/by-puuid/";
    private final SummonerRepository summoners = mock(SummonerRepository.class);
    private final RiotApiService riot = new RiotApiService(org.mockito.Mockito.mock(com.arcane.Arcane.riot.RiotInform.service.RiotCallBudget.class));
    private final SummonerService service = new SummonerService(summoners, riot,
            mock(ChampionRepository.class), mock(MatchService.class), mock(ChampionService.class),
            mock(PythonService.class), mock(SummonerWriteService.class), mock(MatchRawMongoService.class));
    private final MockRestServiceServer upstream = MockRestServiceServer.bindTo(
            (RestTemplate) ReflectionTestUtils.getField(riot, "restTemplate")).build();

    @BeforeEach
    void setTestCredentials() {
        ReflectionTestUtils.setField(riot, "apiKey", "fixture-one");
        ReflectionTestUtils.setField(riot, "secondApiKey", "fixture-two");
        ReflectionTestUtils.setField(riot, "matchKeySlot", 1);
        ReflectionTestUtils.setField(riot, "matchFailoverEnabled", true);
        player("B1");
    }

    @Test
    void applicationLimitRetriesWithMatchedSecondPuuid() throws Exception {
        primaryRateLimit("application");
        upstream.expect(requestTo(MATCH_IDS + "B1/ids?start=20&count=20"))
                .andExpect(header("X-Riot-Token", "fixture-two"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThat(service.loadMatchHistory("Player", "KR1", false, 2).stored()).isFalse();
        upstream.verify();
    }

    @Test
    void missingAliasIsResolvedWithSecondKeyThenRetried() throws Exception {
        player(null);
        when(summoners.bindSecondPuuid(1L, "B1")).thenReturn(1);
        primaryRateLimit("application");
        upstream.expect(requestTo("https://asia.api.riotgames.com/riot/account/v1/accounts/by-riot-id/Player/KR1"))
                .andExpect(header("X-Riot-Token", "fixture-two"))
                .andRespond(withSuccess("{\"puuid\":\"B1\",\"gameName\":\"Player\",\"tagLine\":\"KR1\"}",
                        MediaType.APPLICATION_JSON));
        upstream.expect(requestTo(MATCH_IDS + "B1/ids?start=20&count=20"))
                .andExpect(header("X-Riot-Token", "fixture-two"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThat(service.loadMatchHistory("Player", "KR1", false, 2).stored()).isFalse();
        verify(summoners).bindSecondPuuid(1L, "B1");
        upstream.verify();
    }

    @Test
    void missingAliasThatCannotBeResolvedKeepsTheOriginalLimit() {
        player(null);
        primaryRateLimit("application");
        upstream.expect(requestTo("https://asia.api.riotgames.com/riot/account/v1/accounts/by-riot-id/Player/KR1"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThatThrownBy(() -> service.loadMatchHistory("Player", "KR1", false, 2))
                .isInstanceOf(TooManyRequestFail.class);
        verify(summoners, never()).bindSecondPuuid(anyLong(), anyString());
        upstream.verify();
    }

    @Test
    void sharedLimitDoesNotUseSecondKey() {
        primaryRateLimit("service");

        assertThatThrownBy(() -> service.loadMatchHistory("Player", "KR1", false, 2))
                .isInstanceOf(TooManyRequestFail.class);
        upstream.verify();
    }

    @Test
    void unresolvableAliasDoesNotSendPrimaryPuuidWithSecondKey() {
        player(null);
        primaryRateLimit("method");
        upstream.expect(requestTo("https://asia.api.riotgames.com/riot/account/v1/accounts/by-riot-id/Player/KR1"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> service.loadMatchHistory("Player", "KR1", false, 2))
                .isInstanceOf(TooManyRequestFail.class);
        upstream.verify();
    }

    @Test
    void disabledFailoverDoesNotUseSecondKey() {
        ReflectionTestUtils.setField(riot, "matchFailoverEnabled", false);
        primaryRateLimit("application");

        assertThatThrownBy(() -> service.loadMatchHistory("Player", "KR1", false, 2))
                .isInstanceOf(TooManyRequestFail.class);
        upstream.verify();
    }

    @Test
    void secondLimitEndsAfterOneRetry() {
        primaryRateLimit("application");
        upstream.expect(requestTo(MATCH_IDS + "B1/ids?start=20&count=20"))
                .andExpect(header("X-Riot-Token", "fixture-two"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .header("X-Rate-Limit-Type", "application").header("Retry-After", "17"));

        assertThatThrownBy(() -> service.loadMatchHistory("Player", "KR1", false, 2))
                .isInstanceOfSatisfying(TooManyRequestFail.class,
                        failure -> assertThat(failure.getRetryAfterSeconds()).isEqualTo(17L));
        upstream.verify();
    }

    private void player(String alternatePuuid) {
        when(summoners.findSummonerByTrimmedGameNameAndTagLine("Player", "KR1"))
                .thenReturn(Optional.of(Summoner.builder().id(1L).gameName("Player").tagLine("KR1").puuid("A1").puuid2(alternatePuuid).build()));
    }

    private void primaryRateLimit(String scope) {
        upstream.expect(requestTo(MATCH_IDS + "A1/ids?start=20&count=20"))
                .andExpect(header("X-Riot-Token", "fixture-one"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .header("X-Rate-Limit-Type", scope).header("Retry-After", "30"));
    }
}
