package com.arcane.Arcane.riot.summoner.service;

import com.arcane.Arcane.common.Exception.Fail.TooManyRequestFail;
import com.arcane.Arcane.model.service.PythonService;
import com.arcane.Arcane.riot.Data.Champion.Champion;
import com.arcane.Arcane.riot.Data.Champion.ChampionService;
import com.arcane.Arcane.riot.Data.Champion.repository.ChampionRepository;
import com.arcane.Arcane.riot.Match.domain.Match;
import com.arcane.Arcane.riot.Match.domain.MatchParticipant;
import com.arcane.Arcane.riot.Match.dto.perks.PerksDto;
import com.arcane.Arcane.riot.Match.mongo.MatchRawMongoService;
import com.arcane.Arcane.riot.Match.service.MatchService;
import com.arcane.Arcane.riot.RiotInform.service.RiotApiService;
import com.arcane.Arcane.riot.summoner.domain.Summoner;
import com.arcane.Arcane.riot.summoner.repository.SummonerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MatchHistoryFallbackTest {
    private final SummonerRepository summoners = mock(SummonerRepository.class);
    private final RiotApiService riot = mock(RiotApiService.class);
    private final MatchService matches = mock(MatchService.class);
    private final ChampionService champions = mock(ChampionService.class);
    private final SummonerWriteService writes = mock(SummonerWriteService.class);
    private final MatchRawMongoService rawMatches = mock(MatchRawMongoService.class);
    private final SummonerService service = new SummonerService(summoners, riot,
            mock(ChampionRepository.class), matches, champions, mock(PythonService.class), writes, rawMatches);
    private final TooManyRequestFail limited = new TooManyRequestFail("rate limited", 30L);

    @BeforeEach
    void findKnownPlayer() {
        when(summoners.findSummonerByTrimmedGameNameAndTagLine("Player", "KR1"))
                .thenReturn(Optional.of(Summoner.builder().id(1L).puuid("A1").build()));
        when(riot.getMatchKeySlot()).thenReturn(1);
    }

    @Test
    void returnsStoredMatchesWithoutMarkingARefreshSuccessful() throws Exception {
        when(riot.getSummonerMatches("A1", 1, 1)).thenThrow(limited);
        List<MatchParticipant> participants = IntStream.rangeClosed(1, 10)
                .mapToObj(id -> MatchParticipant.builder().championId(86L)
                        .summoner(Summoner.builder().id((long) id).puuid("A" + id).build())
                        .perks(PerksDto.createMock()).build())
                .toList();
        Match match = Match.builder().matchId("KR_TEST").gameMode("CLASSIC").participants(participants).build();
        when(matches.getRecentStoredMatches(1L)).thenReturn(List.of(match));
        when(champions.getChampionById(86L)).thenReturn(Optional.of(Champion.builder().build()));

        var history = service.loadMatchHistory("Player", "KR1", true, 1);

        assertThat(history.stored()).isTrue();
        assertThat(history.matches()).singleElement()
                .satisfies(result -> assertThat(result.getMetaData().getMatchId()).isEqualTo("KR_TEST"));
        verifyNoInteractions(writes, rawMatches);
    }

    @Test
    void preservesTheOriginalRateLimitWhenThereIsNoStoredMatch() throws Exception {
        when(riot.getSummonerMatches("A1", 1, 1)).thenThrow(limited);
        when(matches.getRecentStoredMatches(1L)).thenReturn(List.of());

        assertThatThrownBy(() -> service.loadMatchHistory("Player", "KR1", false, 1)).isSameAs(limited);
        verifyNoInteractions(writes, rawMatches);
    }

    @Test
    void preservesTheOriginalRateLimitOnLaterPages() throws Exception {
        when(riot.getSummonerMatches("A1", 2, 1)).thenThrow(limited);

        assertThatThrownBy(() -> service.loadMatchHistory("Player", "KR1", false, 2)).isSameAs(limited);
        verifyNoInteractions(matches, writes, rawMatches);
    }
}
