package com.arcane.worker.analysis.service;

import com.arcane.worker.analysis.domain.ChampionMatchUpStat;
import com.arcane.worker.analysis.domain.ChampionPositionStat;
import com.arcane.worker.analysis.repository.ChampionAnalysisSnapshotRepository;
import com.arcane.worker.analysis.repository.ChampionMatchUpStatRepository;
import com.arcane.worker.analysis.repository.ChampionOptionStatRepository;
import com.arcane.worker.analysis.repository.ChampionPositionStatRepository;
import com.arcane.worker.analysis.repository.ChampionRuneStatRepository;
import com.arcane.worker.kafka.event.dto.ChampionAnalysisRequestedEvent;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChampionSmallSampleTest {
    private static final String COLLECTION = "test_participants";
    private static final ChampionAnalysisRequestedEvent REQUEST =
            new ChampionAnalysisRequestedEvent("sample-test", null, 1L, COLLECTION, 420);
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final ChampionAnalysisSnapshotRepository snapshots = mock(ChampionAnalysisSnapshotRepository.class);
    private final ChampionPositionStatRepository positions = mock(ChampionPositionStatRepository.class);
    private final ChampionMatchUpStatRepository matchUps = mock(ChampionMatchUpStatRepository.class);
    private final ChampionAnalysisService analysis = new ChampionAnalysisService(
            mongo, snapshots, positions, mock(ChampionOptionStatRepository.class),
            matchUps, mock(ChampionRuneStatRepository.class));

    @Test
    void streamsMatchesAndLeavesTierEmptyBelowThirtyGames() {
        List<Document> participants = new ArrayList<>();
        participants.add(new Document("matchId", "match-00").append("teamId", 100)
                .append("participantPayload", new Document("championId", 19L)
                        .append("teamPosition", "TOP").append("win", true)));
        IntStream.range(0, 30).forEach(i -> participants.add(
                new Document("matchId", "match-%02d".formatted(i)).append("teamId", 200)
                        .append("championId", 86L).append("teamPosition", "TOP").append("win", false)));
        List<Query> queries = new ArrayList<>();
        AtomicInteger closedStreams = new AtomicInteger();
        when(mongo.stream(any(Query.class), eq(Document.class), eq(COLLECTION))).thenAnswer(call -> {
            queries.add(call.getArgument(0));
            return participants.stream().onClose(closedStreams::incrementAndGet);
        });
        List<ChampionPositionStat> stats = new ArrayList<>();
        doAnswer(call -> {
            stats.addAll(call.getArgument(0));
            return stats;
        }).when(positions).saveAll(any());
        List<ChampionMatchUpStat> opponents = new ArrayList<>();
        doAnswer(call -> {
            opponents.addAll(call.getArgument(0));
            return opponents;
        }).when(matchUps).saveAll(any());

        var result = analysis.analyze(REQUEST, null);

        assertThat(queries).hasSize(2);
        assertThat(queries.get(1).getSortObject()).containsEntry("matchId", 1);
        assertThat(queries.get(1).getFieldsObject()).containsEntry("participantPayload.championId", 1)
                .doesNotContainKey("participantPayload");
        assertThat(closedStreams.get()).isEqualTo(2);
        assertThat(result.totalMatches()).isEqualTo(30);
        assertThat(result.totalParticipants()).isEqualTo(31);
        assertThat(opponents).hasSize(2).allSatisfy(stat -> assertThat(stat.getGames()).isEqualTo(1));
        assertThat(stats).anySatisfy(stat -> {
            assertThat(stat.getChampionId()).isEqualTo(19L);
            assertThat(stat.getGames()).isEqualTo(1);
            assertThat(stat.getTier()).isNull();
        }).anySatisfy(stat -> {
            assertThat(stat.getChampionId()).isEqualTo(86L);
            assertThat(stat.getGames()).isEqualTo(30);
            assertThat(stat.getTier()).isNotNull();
        });
    }

    @Test
    void preservesActiveSnapshotWhenNoParticipantsWereFound() {
        when(mongo.stream(any(Query.class), eq(Document.class), eq(COLLECTION)))
                .thenAnswer(call -> java.util.stream.Stream.empty());

        assertThatThrownBy(() -> analysis.analyze(REQUEST, null))
                .isInstanceOf(ChampionAnalysisService.NoAnalysisDataException.class);
        verify(snapshots, never()).findByActiveTrue();
        verify(positions, never()).saveAll(any());
    }
}
