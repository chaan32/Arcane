package com.arcane.worker.riot.service;

import com.arcane.worker.exception.fail.RiotApiRateLimitException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.mockito.ArgumentMatchers.anyLong;

class RiotMatchApiServiceFailoverTest {
    private static final String BASE = "https://asia.api.riotgames.com";
    private static final RiotMatchBudget.Method IDS = RiotMatchBudget.Method.IDS;
    private static final RiotMatchBudget.Method DETAIL = RiotMatchBudget.Method.DETAIL;

    private final ObjectMapper mapper = new ObjectMapper();
    private final RiotMatchBudget budget = mock(RiotMatchBudget.class);
    private final SummonerAliasStore aliases = mock(SummonerAliasStore.class);
    private final RiotMatchApiService service =
            new RiotMatchApiService(mapper, mock(JdbcTemplate.class), budget, aliases);
    private final MockRestServiceServer upstream = MockRestServiceServer.bindTo(
            (RestTemplate) ReflectionTestUtils.getField(service, "restTemplate")).build();

    @BeforeEach
    void keys() {
        ReflectionTestUtils.setField(service, "apiKey", "one");
        ReflectionTestUtils.setField(service, "secondApiKey", "two");
        ReflectionTestUtils.setField(service, "matchFailoverEnabled", true);
        when(budget.longLimit()).thenReturn(100);
    }

    @Test
    void limitedKeyOneLearnsTheAliasThenUsesKeyTwo() {
        when(aliases.findRiotId("A1")).thenReturn(new String[]{"Player", "KR1"});
        when(aliases.bind("A1", "B1")).thenReturn(true);
        when(budget.acquire(IDS, List.of("one"))).thenThrow(new RiotApiRateLimitException("limit", 5, true));
        when(budget.acquire(IDS, List.of("two"))).thenReturn(0);
        when(budget.acquire(IDS, List.of("one", "two"))).thenReturn(1);
        upstream.expect(requestTo(BASE + "/riot/account/v1/accounts/by-riot-id/Player/KR1"))
                .andExpect(header("X-Riot-Token", "two"))
                .andRespond(withSuccess("{\"puuid\":\"B1\"}", MediaType.APPLICATION_JSON));
        upstream.expect(requestTo(BASE + "/lol/match/v5/matches/by-puuid/B1/ids?start=0&count=20"))
                .andExpect(header("X-Riot-Token", "two"))
                .andRespond(withSuccess("[\"KR_1\",\"KR_2\"]", MediaType.APPLICATION_JSON));

        assertThat(service.getMatchIdsByPuuid("A1", 20, null)).containsExactly("KR_1", "KR_2");
        verify(aliases).bind("A1", "B1");
        upstream.verify();
    }

    @Test
    void limitedKeyOneWithoutKnownNameKeepsTheLimit() {
        when(aliases.findRiotId("A1")).thenReturn(null);
        when(budget.acquire(IDS, List.of("one"))).thenThrow(new RiotApiRateLimitException("limit", 5, true));

        assertThatThrownBy(() -> service.getMatchIdsByPuuid("A1", 20, null))
                .isInstanceOf(RiotApiRateLimitException.class);
        upstream.verify();
    }

    @Test
    void knownAliasUsesKeyTwoWhenKeyOneHasNoBudget() {
        when(aliases.findAlias("A1")).thenReturn("B1");
        when(budget.acquire(IDS, List.of("one", "two"))).thenReturn(1);
        upstream.expect(requestTo(BASE + "/lol/match/v5/matches/by-puuid/B1/ids?start=0&count=20"))
                .andExpect(header("X-Riot-Token", "two"))
                .andRespond(withSuccess("[\"KR_1\"]", MediaType.APPLICATION_JSON));

        assertThat(service.getMatchIdsByPuuid("A1", 20, null)).containsExactly("KR_1");
        verify(aliases, never()).findRiotId(anyString());
        upstream.verify();
    }

    @Test
    void expiredKeyTwoFallsBackToKeyOneAndIsPaused() {
        when(aliases.findAlias("A1")).thenReturn("B1");
        when(budget.acquire(IDS, List.of("one", "two"))).thenReturn(1);
        upstream.expect(requestTo(BASE + "/lol/match/v5/matches/by-puuid/B1/ids?start=0&count=20"))
                .andExpect(header("X-Riot-Token", "two"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        upstream.expect(ExpectedCount.times(2), requestTo(BASE + "/lol/match/v5/matches/by-puuid/A1/ids?start=0&count=20"))
                .andExpect(header("X-Riot-Token", "one"))
                .andRespond(withSuccess("[\"KR_1\"]", MediaType.APPLICATION_JSON));

        assertThat(service.getMatchIdsByPuuid("A1", 20, null)).containsExactly("KR_1");
        assertThat(service.getMatchIdsByPuuid("A1", 20, null)).containsExactly("KR_1");
        upstream.verify();
    }

    @Test
    void expiredKeyTwoKeepsTheLimitWhenKeyOneIsLimited() {
        when(budget.acquire(DETAIL, List.of("one", "two"))).thenReturn(0);
        when(budget.markLimited(any(), anyString(), any(), anyLong())).thenReturn(true);
        upstream.expect(requestTo(BASE + "/lol/match/v5/matches/KR_1"))
                .andExpect(header("X-Riot-Token", "one"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        upstream.expect(requestTo(BASE + "/lol/match/v5/matches/KR_1"))
                .andExpect(header("X-Riot-Token", "two"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> service.getMatchDetail("KR_1")).isInstanceOf(RiotApiRateLimitException.class);
        upstream.verify();
    }

    @Test
    void keyTwoDetailKeepsUnknownParticipantsUnderAPlaceholder() {
        when(budget.acquire(DETAIL, List.of("one", "two"))).thenReturn(1);
        upstream.expect(requestTo(BASE + "/lol/match/v5/matches/KR_1"))
                .andExpect(header("X-Riot-Token", "two"))
                .andRespond(withSuccess(match("Q", 0).toString(), MediaType.APPLICATION_JSON));

        var participants = service.getMatchDetail("KR_1").path("info").path("participants");

        assertThat(participants.get(0).path("puuid").asText()).isEqualTo("k2:Q0");
        assertThat(participants.get(9).path("puuid").asText()).isEqualTo("k2:Q9");
        upstream.verify();
    }

    @Test
    void keyTwoIsNotUsedWhenTheRefreshedPlayerIsUnknownToIt() {
        when(budget.acquire(DETAIL, List.of("one"))).thenThrow(new RiotApiRateLimitException("limit", 5, true));

        assertThat(service.canUseSecondKeyFor("A1")).isFalse();
        assertThatThrownBy(() -> service.getMatchDetail("KR_1", false)).isInstanceOf(RiotApiRateLimitException.class);
        upstream.verify();
    }

    @Test
    void alignedSecondResponseBindsAllTenAliases() {
        when(aliases.countAliased(anyList())).thenReturn(0);
        when(budget.acquire(DETAIL, List.of("two"))).thenReturn(0);
        upstream.expect(requestTo(BASE + "/lol/match/v5/matches/KR_1"))
                .andExpect(header("X-Riot-Token", "two"))
                .andRespond(withSuccess(match("Q", 0).toString(), MediaType.APPLICATION_JSON));

        service.learnAliases("KR_1", slots("P", 0));

        for (int i = 0; i < 10; i++) {
            verify(aliases).bind("P" + i, "Q" + i);
        }
        upstream.verify();
    }

    @Test
    void misalignedSecondResponseBindsNothing() {
        when(aliases.countAliased(anyList())).thenReturn(0);
        when(budget.acquire(DETAIL, List.of("two"))).thenReturn(0);
        upstream.expect(requestTo(BASE + "/lol/match/v5/matches/KR_1"))
                .andRespond(withSuccess(match("Q", 1).toString(), MediaType.APPLICATION_JSON));

        service.learnAliases("KR_1", slots("P", 0));

        verify(aliases, never()).bind(anyString(), anyString());
        upstream.verify();
    }

    @Test
    void fullyKnownMatchDoesNotSpendKeyTwo() {
        when(aliases.countAliased(anyList())).thenReturn(10);

        service.learnAliases("KR_1", slots("P", 0));

        verify(budget, never()).acquire(any(), anyList());
        upstream.verify();
    }

    @Test
    void busyKeyTwoSkipsLearningToKeepBudgetForRealWork() {
        when(aliases.countAliased(anyList())).thenReturn(0);
        when(budget.recentUse("two")).thenReturn(50);

        service.learnAliases("KR_1", slots("P", 0));

        verify(budget, never()).acquire(any(), anyList());
        verify(aliases, never()).bind(anyString(), anyString());
        upstream.verify();
    }

    @Test
    void sharedBudgetEmptyLearnsNothing() {
        when(aliases.countAliased(anyList())).thenReturn(0);
        when(budget.acquire(eq(DETAIL), anyList())).thenThrow(new RiotApiRateLimitException("limit", 5, false));

        service.learnAliases("KR_1", slots("P", 0));

        verify(aliases, never()).bind(anyString(), anyString());
        upstream.verify();
    }

    private List<RiotMatchApiService.Slot> slots(String prefix, int championShift) {
        List<RiotMatchApiService.Slot> slots = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            slots.add(new RiotMatchApiService.Slot(prefix + i, i + 1, i < 5 ? 100 : 200, 10 + i + championShift,
                    i, i + 1, i + 2, "name" + i));
        }
        return slots;
    }

    private ObjectNode match(String prefix, int championShift) {
        ObjectNode root = mapper.createObjectNode();
        ArrayNode participants = root.putObject("info").putArray("participants");
        for (var slot : slots(prefix, championShift)) {
            participants.addObject().put("puuid", slot.puuid()).put("participantId", slot.participantId())
                    .put("teamId", slot.teamId()).put("championId", slot.championId()).put("kills", slot.kills())
                    .put("deaths", slot.deaths()).put("assists", slot.assists())
                    .put("riotIdGameName", slot.riotIdGameName());
        }
        return root;
    }
}
