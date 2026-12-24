package com.arcane.worker.ranker.service;

import com.arcane.worker.common.redis.SummonerCreationLock;
import com.arcane.worker.dataset.service.SummonerIdentityStore;
import com.arcane.worker.kafka.event.dto.RankingUpdateRequestedEvent;
import com.arcane.worker.ranker.dto.RiotRankerDto;
import com.arcane.worker.ranker.tier.Tier;
import com.arcane.worker.redis.RedisService;
import com.arcane.worker.redis.dto.RedisRankerDto;
import com.arcane.worker.riot.dto.FromRiotRankerResDto;
import com.arcane.worker.riot.dto.ProfileResDto;
import com.arcane.worker.riot.dto.RiotAccountDto;
import com.arcane.worker.riot.service.RiotApiService;
import com.arcane.worker.summoner.service.SummonerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 분리된 테스트 DB에서만 실행한다. summoner를 비운다. */
@EnabledIfEnvironmentVariable(named = "ARCANE_TEST_ISOLATED_DB", matches = "arcane_verify_[a-z0-9]+")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({RankingService.class, SummonerService.class, SummonerIdentityStore.class})
class RankingBulkUpdateIT {
    private static final int MASTERS = 1_200;

    @DynamicPropertySource
    static void isolated(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:mysql://localhost:3307/" + System.getenv("ARCANE_TEST_ISOLATED_DB"));
        registry.add("spring.datasource.username", () -> "root");
    }

    @Autowired RankingService ranking;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean RiotApiService riot;
    @MockitoBean RedisService redis;
    @MockitoBean SummonerCreationLock lock;

    private final Map<Tier, List<RedisRankerDto>> published = new java.util.EnumMap<>(Tier.class);

    @BeforeEach
    void rankers() throws Exception {
        jdbc.update("DELETE FROM summoner");
        when(lock.execute(anyString(), any())).thenAnswer(call -> call.<Supplier<?>>getArgument(1).get());
        doAnswer(call -> published.put(call.getArgument(1), new ArrayList<>(call.<Queue<RedisRankerDto>>getArgument(0))))
                .when(redis).updateRedisRanking(any(), any());
        for (Tier tier : Tier.values()) {
            int size = tier == Tier.MASTER ? MASTERS : 3;
            when(riot.getLeagueByTier(tier)).thenReturn(league(tier, size));
            when(redis.getRankersPuuid("ranking:" + tier.getKey()))
                    .thenAnswer(call -> published.get(tier).stream().map(RedisRankerDto::getPuuid).toList());
            jdbc.batchUpdate("""
                    INSERT INTO summoner (puuid, game_name, trimmed_game_name, tag_line, solo_rank_tier, solo_rank_lp,
                                          solo_rank_win, solo_rank_defeat, icon, level, create_at, update_at)
                    VALUES (?, 'n', 'n', 'KR1', ?, ?, 10, 5, 1, 30, NOW(), NOW())
                    """, IntStream.range(0, size)
                    .mapToObj(i -> new Object[]{puuid(tier, i), tier.getKey(), i}).toList());
        }
    }

    @Test
    void readsRankersInBulkAndKeepsOrderScoresAndNewcomers() throws Exception {
        // 5번은 점수가 바뀌었고, 7번은 DB에 없고, 8번은 Riot에도 없고, 9번은 프로필이 비어 있다
        jdbc.update("UPDATE summoner SET solo_rank_lp = 999999 WHERE puuid = ?", puuid(Tier.MASTER, 5));
        jdbc.update("DELETE FROM summoner WHERE puuid IN (?, ?)", puuid(Tier.MASTER, 7), puuid(Tier.MASTER, 8));
        jdbc.update("UPDATE summoner SET icon = NULL WHERE puuid = ?", puuid(Tier.MASTER, 9));
        when(riot.getSummonerByPuuid(puuid(Tier.MASTER, 7)))
                .thenReturn(new RiotAccountDto(puuid(Tier.MASTER, 7), "New Player", "KR1"));
        when(riot.getSummonerByPuuid(puuid(Tier.MASTER, 8)))
                .thenThrow(new com.arcane.worker.exception.fail.CannotFoundSummoner("gone"));
        when(riot.getProfileInfo(anyString())).thenReturn(new ProfileResDto(77, 88));

        long selects = selects();
        long started = System.nanoTime();
        ranking.updateRanking(event());
        System.out.printf("RANKING rankers=%d selects=%d ms=%d%n", MASTERS + 6, selects() - selects,
                (System.nanoTime() - started) / 1_000_000);

        List<RedisRankerDto> masters = published.get(Tier.MASTER);
        assertThat(masters).hasSize(MASTERS - 1);
        assertThat(masters).extracting(RedisRankerDto::getLp)
                .isSortedAccordingTo(java.util.Comparator.reverseOrder());
        assertThat(masters).filteredOn(r -> r.getPuuid().equals(puuid(Tier.MASTER, 5)))
                .singleElement().satisfies(r -> assertThat(r.getLp()).isEqualTo(5));
        assertThat(masters).filteredOn(r -> r.getPuuid().equals(puuid(Tier.MASTER, 7)))
                .singleElement().satisfies(r -> assertThat(r.getTier()).isEqualTo("master"));
        assertThat(jdbc.queryForObject("SELECT solo_rank_lp FROM summoner WHERE puuid = ?", Integer.class,
                puuid(Tier.MASTER, 5))).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT icon FROM summoner WHERE puuid = ?", Integer.class,
                puuid(Tier.MASTER, 9))).isEqualTo(77);
        verify(riot).getProfileInfo(puuid(Tier.MASTER, 7));
        verify(riot, never()).getProfileInfo(eq(puuid(Tier.MASTER, 5)));
        assertThat(selects() - selects).isLessThan(100);
    }

    private long selects() {
        return jdbc.queryForObject("SELECT COALESCE(SUM(COUNT_STAR), 0) FROM performance_schema.events_statements_summary_by_digest"
                + " WHERE SCHEMA_NAME = DATABASE() AND DIGEST_TEXT LIKE 'SELECT%'", Long.class);
    }

    private static String puuid(Tier tier, int index) {
        return tier.getKey() + "-" + index;
    }

    private static FromRiotRankerResDto league(Tier tier, int size) {
        FromRiotRankerResDto league = new FromRiotRankerResDto();
        league.setEntries(new ArrayList<>(IntStream.range(0, size).mapToObj(i -> {
            RiotRankerDto ranker = new RiotRankerDto();
            ranker.setPuuid(puuid(tier, i));
            ranker.setLeaguePoints(i);
            ranker.setWins(10);
            ranker.setLosses(5);
            return ranker;
        }).toList()));
        return league;
    }

    private static RankingUpdateRequestedEvent event() {
        return new RankingUpdateRequestedEvent("e", "j", "k", 1L, null, "t", null);
    }
}
