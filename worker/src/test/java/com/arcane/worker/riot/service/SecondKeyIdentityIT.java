package com.arcane.worker.riot.service;

import com.arcane.worker.common.redis.SummonerCreationLock;
import com.arcane.worker.dataset.service.MatchDatasetPersistenceService;
import com.arcane.worker.dataset.service.MatchScoreClient;
import com.arcane.worker.dataset.service.SummonerIdentityStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.Collections;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 분리된 테스트 DB에서만 실행한다. summoner, match_info, match_participant를 비운다. */
@EnabledIfEnvironmentVariable(named = "ARCANE_TEST_ISOLATED_DB", matches = "arcane_verify_[a-z0-9]+")
class SecondKeyIdentityIT {
    private final DriverManagerDataSource source = new DriverManagerDataSource(
            "jdbc:mysql://localhost:3307/" + System.getenv("ARCANE_TEST_ISOLATED_DB"), "root",
            System.getenv("SPRING_DATASOURCE_PASSWORD"));
    private final JdbcTemplate jdbc = new JdbcTemplate(source);
    private final DataSourceTransactionManager transactions = new DataSourceTransactionManager(source);
    private final SummonerCreationLock lock = mock(SummonerCreationLock.class);
    private final SummonerIdentityStore identities = new SummonerIdentityStore(jdbc, lock, transactions);
    private final SummonerAliasStore aliases = new SummonerAliasStore(jdbc, transactions);
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM match_participant");
        jdbc.update("DELETE FROM match_info");
        jdbc.update("DELETE FROM summoner");
        when(lock.execute(anyString(), any())).thenAnswer(call -> call.<Supplier<?>>getArgument(1).get());
    }

    @Test
    void keyOneTakesOverTheRowKeyTwoCreated() {
        Long id = identities.findOrCreate("k2:B", "Hide on bush", "KR1");
        assertThat(aliases.findAlias("k2:B")).isEqualTo("B");

        assertThat(identities.findOrCreate("A", "Hide on bush", "KR1")).isEqualTo(id);
        assertThat(aliases.findAlias("A")).isEqualTo("B");
        assertThat(count("summoner")).isOne();
    }

    @Test
    void keyTwoLinksToTheRowKeyOneCreated() {
        Long id = identities.findOrCreate("A", "Player", "KR1");

        assertThat(identities.findOrCreate("k2:B", "Player", "KR1")).isEqualTo(id);
        assertThat(aliases.findAlias("A")).isEqualTo("B");
    }

    @Test
    void differentOrMissingNamesAreNeverLinked() {
        identities.findOrCreate("k2:B", "Player", "KR1");
        identities.findOrCreate("A", "player", "KR1");
        identities.findOrCreate("k2:C", null, null);
        identities.findOrCreate("D", null, null);

        assertThat(count("summoner")).isEqualTo(4);
    }

    @Test
    void sameMatchFromBothKeysStaysTenParticipantsAndRenamedPlayersAreMerged() {
        MatchScoreClient scores = mock(MatchScoreClient.class);
        when(scores.predict(any(), any())).thenReturn(Collections.nCopies(10, 50));
        var persistence = new MatchDatasetPersistenceService(jdbc, null, mapper, identities, transactions, scores);

        persistence.persist("KR_1", match("k2:B", "old"), true, false);
        // 같은 경기를 키 1로 다시 받았는데 이름이 달라 다른 행으로 풀린 경우
        persistence.persist("KR_1", match("A", "new"), true, false);
        assertThat(count("match_participant")).isEqualTo(10);
        assertThat(count("summoner")).isEqualTo(20);

        assertThat(aliases.bind("A0", "B0")).isTrue();
        assertThat(count("summoner")).isEqualTo(19);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM match_participant p JOIN summoner s ON s.id = p.summoner_id"
                + " WHERE s.puuid = 'A0' AND s.puuid2 = 'B0'", Integer.class)).isOne();
    }

    @Test
    void playersSeenInTheSameMatchAreNotMerged() {
        MatchScoreClient scores = mock(MatchScoreClient.class);
        when(scores.predict(any(), any())).thenReturn(Collections.nCopies(10, 50));
        ObjectNode match = match("k2:B", "p");
        ((ObjectNode) match.at("/info/participants/1")).put("puuid", "A");
        new MatchDatasetPersistenceService(jdbc, null, mapper, identities, transactions, scores)
                .persist("KR_1", match, true, false);

        assertThat(aliases.bind("A", "B0")).isFalse();
        assertThat(count("match_participant")).isEqualTo(10);
        assertThat(count("summoner")).isEqualTo(10);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private ObjectNode match(String puuid, String name) {
        ObjectNode root = mapper.createObjectNode();
        var info = root.putObject("info");
        info.put("gameMode", "CLASSIC").put("gameDuration", 1800);
        var participants = info.putArray("participants");
        for (int i = 0; i < 10; i++) {
            participants.addObject().put("puuid", puuid + i).put("riotIdGameName", name + i).put("riotIdTagline", "KR1");
        }
        return root;
    }
}
