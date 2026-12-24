package com.arcane.Arcane.riot.summoner.service;

import com.arcane.Arcane.riot.Match.dto.InfoDto;
import com.arcane.Arcane.riot.Match.dto.MatchDto;
import com.arcane.Arcane.riot.Match.dto.MetadataDto;
import com.arcane.Arcane.riot.Match.dto.ParticipantDto;
import com.arcane.Arcane.riot.Data.Champion.ChampionService;
import com.arcane.Arcane.riot.Data.Champion.repository.ChampionRepository;
import com.arcane.Arcane.riot.Match.mongo.MatchRawMongoService;
import com.arcane.Arcane.riot.Match.service.MatchService;
import com.arcane.Arcane.riot.RiotInform.dto.RiotAccountDto;
import com.arcane.Arcane.riot.RiotInform.service.RiotApiService;
import com.arcane.Arcane.riot.summoner.domain.Summoner;
import com.arcane.Arcane.riot.summoner.repository.SummonerRepository;
import com.arcane.Arcane.model.service.PythonService;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MatchIdentityTest {
    @Test
    void learnsTheSecondPuuidBeforeQueryingWithKeyTwo() throws Exception {
        SummonerRepository repository = mock(SummonerRepository.class);
        RiotApiService riot = mock(RiotApiService.class);
        SummonerService service = new SummonerService(repository, riot, mock(ChampionRepository.class),
                mock(MatchService.class), mock(ChampionService.class), mock(PythonService.class),
                mock(SummonerWriteService.class), mock(MatchRawMongoService.class));
        when(repository.findSummonerByTrimmedGameNameAndTagLine("Player", "KR1"))
                .thenReturn(Optional.of(Summoner.builder().id(42L).puuid("AAA").build()));
        when(riot.getMatchKeySlot()).thenReturn(2);
        RiotAccountDto primary = new RiotAccountDto();
        primary.setGameName("Player");
        primary.setTagLine("KR1");
        primary.setPuuid("AAA");
        RiotAccountDto secondary = new RiotAccountDto();
        secondary.setPuuid("BBB");
        when(riot.getSummonerByPuuid("AAA")).thenReturn(primary);
        when(riot.getSummonerInfo("Player", "KR1", 2)).thenReturn(secondary);
        when(repository.bindSecondPuuid(42L, "BBB")).thenReturn(1);
        when(riot.getSummonerMatches("BBB", 1, 2)).thenReturn(new String[0]);

        assertThat(service.getSummonerMatches("Player", "KR1", false, 1)).isEmpty();
        verify(repository).bindSecondPuuid(42L, "BBB");
        verify(riot).getSummonerMatches("BBB", 1, 2);
        verify(riot, never()).getSummonerMatches("AAA", 1, 2);
    }

    @Test
    void replacesThePlaceholderWithThePrimaryPuuidBeforeUsingIt() throws Exception {
        SummonerRepository repository = mock(SummonerRepository.class);
        RiotApiService riot = mock(RiotApiService.class);
        SummonerService service = new SummonerService(repository, riot, mock(ChampionRepository.class),
                mock(MatchService.class), mock(ChampionService.class), mock(PythonService.class),
                mock(SummonerWriteService.class), mock(MatchRawMongoService.class));
        Summoner claimed = Summoner.builder().id(42L).puuid("AAA").puuid2("BBB").build();
        when(repository.findSummonerByTrimmedGameNameAndTagLine("Player", "KR1"))
                .thenReturn(Optional.of(Summoner.builder().id(42L).puuid("k2:BBB").puuid2("BBB").build()));
        when(riot.getSummonerPuuid("Player", "KR1")).thenReturn("AAA");
        when(repository.findSummonerByPuuid("AAA")).thenReturn(Optional.of(claimed));

        assertThat(service.resolveSummoner("Player", "KR1")).isSameAs(claimed);
        verify(repository).claimPlaceholder(42L, "AAA");
    }

    @Test
    void nameLookupPrefersTheRowWithAPrimaryPuuid() {
        SummonerRepository repository = mock(SummonerRepository.class);
        Summoner placeholder = Summoner.builder().id(1L).puuid("k2:BBB").build();
        Summoner primary = Summoner.builder().id(2L).puuid("AAA").build();
        when(repository.findSummonerByTrimmedGameNameAndTagLine("Player", "KR1")).thenCallRealMethod();
        when(repository.findAllByTrimmedGameNameAndTagLineOrderByIdAsc("Player", "KR1"))
                .thenReturn(List.of(placeholder, primary), List.of(placeholder), List.of());

        assertThat(repository.findSummonerByTrimmedGameNameAndTagLine("Player", "KR1")).contains(primary);
        assertThat(repository.findSummonerByTrimmedGameNameAndTagLine("Player", "KR1")).contains(placeholder);
        assertThat(repository.findSummonerByTrimmedGameNameAndTagLine("Player", "KR1")).isEmpty();
    }

    @Test
    void usesRiotParticipantIdsInsteadOfResponseOrderAndRejectsAmbiguousMatches() {
        ParticipantDto first = participant(1, "A");
        ParticipantDto second = participant(2, "B");
        MatchDto match = match(List.of(second, first));

        assertThat(SummonerService.participantsBySlot("KR_TEST", match)).containsEntry(1, first);
        assertThatThrownBy(() -> SummonerService.participantsBySlot("KR_OTHER", match))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> SummonerService.participantsBySlot("KR_TEST",
                match(List.of(first, participant(1, "C"))))).isInstanceOf(ResponseStatusException.class);
    }

    private static MatchDto match(List<ParticipantDto> participants) {
        MatchDto match = new MatchDto();
        MetadataDto metadata = new MetadataDto();
        metadata.setMatchId("KR_TEST");
        match.setMetadata(metadata);
        InfoDto info = new InfoDto();
        info.setParticipants(participants);
        match.setInfo(info);
        return match;
    }

    private static ParticipantDto participant(int id, String puuid) {
        ParticipantDto participant = new ParticipantDto();
        participant.setParticipantId(id);
        participant.setPuuid(puuid);
        return participant;
    }
}
