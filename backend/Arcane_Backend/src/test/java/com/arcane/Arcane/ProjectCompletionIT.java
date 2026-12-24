package com.arcane.Arcane;

import com.arcane.Arcane.common.Redis.SummonerCreationLock;
import com.arcane.Arcane.riot.Data.ChampionInitializer;
import com.arcane.Arcane.riot.Data.GameDataOperations;
import com.arcane.Arcane.riot.Data.GameDataOperations.Resource;
import com.arcane.Arcane.riot.Match.service.MatchService;
import com.arcane.Arcane.riot.summoner.domain.Summoner;
import com.arcane.Arcane.riot.summoner.service.SummonerWriteService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "ARCANE_TEST_ISOLATED_DB", matches = "arcane_verify_[a-z0-9]+")
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.kafka.listener.auto-startup=false",
        "spring.kafka.admin.auto-create=false"
})
@AutoConfigureMockMvc
class ProjectCompletionIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired MongoTemplate mongo;
    @Autowired StringRedisTemplate redis;
    @Autowired SummonerWriteService summoners;
    @Autowired SummonerCreationLock lock;
    @MockitoBean ChampionInitializer championInitializer;
    @MockitoBean GameDataOperations data;
    @MockitoBean MatchService matches;

    @Test
    void exposesTypedAdminOperationsAndPreservesTimelineJson() throws Exception {
        mvc.perform(get("/api/v1/admin/service-readiness")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/service-readiness").with(asRole("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/service-readiness").with(asRole("ADMIN"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.services.length()").value(4))
                .andExpect(jsonPath("$.services[1].role").value("WORKER"));
        mvc.perform(get("/import/champion")).andExpect(status().isUnauthorized());
        mvc.perform(get("/import/champion").with(asRole("ADMIN"))).andExpect(status().isMethodNotAllowed());

        mvc.perform(post("/api/v1/admin/data-imports/champions").with(asRole("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/data-imports/champions").with(asRole("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
        verify(data).run(Resource.CHAMPIONS);
        mvc.perform(post("/api/v1/admin/data-imports/missing").with(asRole("ADMIN")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").isString());

        given(data.patchVersion(false)).willReturn("16.24.1");
        mvc.perform(get("/api/v1/game-data/patch-version")).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value("16.24.1"));
        mvc.perform(post("/api/v1/tune/score-submissions").with(asRole("ADMIN")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"0_0\":85,\"0_1\":70}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.receivedCount").value(2));
        mvc.perform(post("/api/v1/tune/score-submissions").with(asRole("ADMIN")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"0_0\":101}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").isString());

        given(matches.findEventsByMatchId("KR_TEST")).willReturn(
                Map.of("player-a", List.of(mapper.createObjectNode().put("timestamp", 12345))));
        mvc.perform(get("/api/v1/summoner/match/timeline/all").param("matchId", "KR_TEST")).andExpect(status().isOk())
                .andExpect(jsonPath("$['player-a'][0].timestamp").value(12345));
    }

    @Test
    void databaseInventoryCountsTablesAndCollectionsForAdminsOnly() throws Exception {
        String database = System.getenv("ARCANE_TEST_ISOLATED_DB");
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(database);
        assertThat(mongo.getDb().getName()).isEqualTo(database);

        mvc.perform(get("/api/v1/admin/database-inventory")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/database-inventory").with(asRole("USER")))
                .andExpect(status().isForbidden());

        jdbc.execute("CREATE TABLE inventory_fixture (id INTEGER PRIMARY KEY)");
        jdbc.update("INSERT INTO inventory_fixture VALUES (1), (2), (3)");
        try {
            mongo.getCollection("inventory_fixture").insertMany(List.of(new Document("value", 1), new Document("value", 2)));
            mvc.perform(get("/api/v1/admin/database-inventory").with(asRole("ADMIN")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.mysql.available").value(true))
                    .andExpect(jsonPath("$.mongodb.available").value(true))
                    .andExpect(jsonPath("$.mysql.entries[?(@.name == 'inventory_fixture')].count")
                            .value(org.hamcrest.Matchers.contains(3)))
                    .andExpect(jsonPath("$.mongodb.entries[?(@.name == 'inventory_fixture')].count")
                            .value(org.hamcrest.Matchers.contains(2)));
        } finally {
            mongo.dropCollection("inventory_fixture");
            jdbc.execute("DROP TABLE inventory_fixture");
        }
    }

    @Test
    void sharesCreationLockWithAnIndependentClientAndKeepsOneRow() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(System.getenv("ARCANE_TEST_ISOLATED_DB"));
        String puuid = "shared-create-" + UUID.randomUUID();
        String key = "arcane:summoner:create:" + puuid;
        assertThat(redis.opsForValue().setIfAbsent(key, "worker-test-owner", Duration.ofSeconds(10))).isTrue();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var initial = executor.submit(() -> summoners.insertIgnoreAndFind(candidate(puuid)).getId());
            try {
                assertThatThrownBy(() -> initial.get(180, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM summoner WHERE puuid = ?", Integer.class, puuid))
                        .isZero();
            } finally {
                redis.delete(key);
            }

            var tasks = new ArrayList<java.util.concurrent.Future<Long>>();
            for (int index = 0; index < 8; index++) {
                tasks.add(executor.submit(() -> summoners.insertIgnoreAndFind(candidate(puuid)).getId()));
            }

            Long id = initial.get(5, TimeUnit.SECONDS);
            for (var task : tasks) assertThat(task.get(5, TimeUnit.SECONDS)).isEqualTo(id);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM summoner WHERE puuid = ?", Integer.class, puuid))
                    .isEqualTo(1);

            lock.execute(puuid, () -> {
                redis.opsForValue().set(key, "new-owner", Duration.ofSeconds(10));
                return null;
            });
            assertThat(redis.opsForValue().get(key)).isEqualTo("new-owner");
        } finally {
            redis.delete(key);
            jdbc.update("DELETE FROM summoner WHERE puuid = ?", puuid);
        }
    }

    private Summoner candidate(String puuid) {
        return Summoner.builder().puuid(puuid).gameName("Fixture").tagLine("TST")
                .trimmedGameName("Fixture").build();
    }

    private RequestPostProcessor asRole(String role) {
        return authentication(new UsernamePasswordAuthenticationToken("fixture", null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
