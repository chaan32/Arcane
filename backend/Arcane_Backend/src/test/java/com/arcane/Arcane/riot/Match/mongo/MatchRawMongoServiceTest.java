package com.arcane.Arcane.riot.Match.mongo;

import com.arcane.Arcane.riot.Match.dto.InfoDto;
import com.arcane.Arcane.riot.Match.dto.MatchDto;
import com.arcane.Arcane.riot.Match.dto.ParticipantDto;
import com.arcane.Arcane.riot.summoner.domain.Summoner;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MatchRawMongoServiceTest {
    @Test
    void twoCredentialsSavingTheSameMatchKeepTenCanonicalParticipants() {
        MatchRawDocumentRepository repository = mock(MatchRawDocumentRepository.class);
        Map<String, MatchParticipantRawDocument> documents = new HashMap<>();
        when(repository.findById(any())).thenAnswer(call -> Optional.ofNullable(documents.get(call.getArgument(0))));
        when(repository.save(any())).thenAnswer(call -> {
            MatchParticipantRawDocument document = call.getArgument(0);
            documents.put(document.getId(), document);
            return document;
        });
        MatchRawMongoService service = new MatchRawMongoService(repository, new ObjectMapper());

        for (String prefix : List.of("A", "B")) {
            Map<String, Summoner> identities = new HashMap<>();
            InfoDto info = new InfoDto();
            info.setParticipants(java.util.stream.IntStream.rangeClosed(1, 10).mapToObj(slot -> {
                ParticipantDto participant = new ParticipantDto();
                participant.setPuuid(prefix + slot);
                identities.put(participant.getPuuid(), Summoner.builder().id((long) slot).puuid("A" + slot).build());
                return participant;
            }).toList());
            MatchDto match = new MatchDto();
            match.setInfo(info);
            service.saveParticipants("KR_TEST", match, identities);
        }

        assertThat(documents).hasSize(10);
        assertThat(documents.get("KR_TEST:summoner:1"))
                .extracting(MatchParticipantRawDocument::getSummonerId, MatchParticipantRawDocument::getPuuid)
                .containsExactly(1L, "A1");
    }
}
