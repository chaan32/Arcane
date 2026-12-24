package com.arcane.Arcane;

import com.arcane.Arcane.common.Auth.jwt.JwtUtil;
import com.arcane.Arcane.model.service.PythonService;
import com.arcane.Arcane.riot.Data.ChampionInitializer;
import com.arcane.Arcane.riot.Data.GameDataOperations;
import com.arcane.Arcane.riot.Data.GameDataOperations.Resource;
import com.arcane.Arcane.riot.RiotInform.service.RiotApiService;
import com.arcane.Arcane.riot.summoner.service.SummonerSearchService;
import com.arcane.Arcane.web.PatchNote.service.RiotPatchNoteCrawlerService;
import com.arcane.Arcane.web.User.domain.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.TestInstance;
import com.arcane.Arcane.web.User.domain.User;
import com.arcane.Arcane.web.User.repository.UserRepository;
import java.util.EnumMap;
import java.util.UUID;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "ARCANE_TEST_ISOLATED_DB", matches = "arcane_verify_[a-z0-9]+")
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.kafka.listener.auto-startup=false",
        "spring.kafka.admin.auto-create=false"
})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ManagementApiAuthorizationIT {
    @Autowired UserRepository users;
    private final EnumMap<Role, User> principals = new EnumMap<>(Role.class);

    @BeforeAll
    void createTestUsers() {
        for (Role role : new Role[]{Role.USER, Role.ADMIN}) {
            principals.put(role, users.saveAndFlush(User.builder()
                    .loginId("management-test-" + UUID.randomUUID()).role(role).nickName("권한검증" + UUID.randomUUID().toString().substring(0, 8)).build()));
        }
    }

    @AfterAll
    void deleteTestUsers() {
        principals.values().forEach(user -> users.deleteById(user.getId()));
    }

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @MockitoBean ChampionInitializer championInitializer;
    @MockitoBean GameDataOperations data;
    @MockitoBean SummonerSearchService search;
    @MockitoBean PythonService python;
    @MockitoBean RiotApiService riot;
    @MockitoBean RiotPatchNoteCrawlerService patchNotes;

    @ParameterizedTest
    @CsvSource({
            "POST, /import/update-ranker/directly",
            "POST, /import/set-statistics/mock-data",
            "GET, /import/get/current-patchVersion/direct",
            "POST, /api/v1/summoner/search/elasticsearch/reindex",
            "GET, /api/v1/summoner/search/benchmark?keyword=fixture",
            "GET, /api/v1/modeling/score/benchmark",
            "GET, /api/v1/tune/score/benchmark",
            "GET, /api/v1/tune/learning-data?puuid=fixture",
            "POST, /api/v1/tune/score-submissions",
            "DELETE, /api/v1/patchnote/riot/cache"
    })
    void rejectsAnonymousAndUserBeforeCallingServices(String method, String url) throws Exception {
        HttpMethod httpMethod = HttpMethod.valueOf(method);
        mvc.perform(request(httpMethod, url)).andExpect(status().isUnauthorized());
        mvc.perform(request(httpMethod, url).header(HttpHeaders.AUTHORIZATION, authorization(Role.USER)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(data, search, python, riot, patchNotes);
    }

    @Test
    void routesAuthorizedAdminRequestsToTheManagementServices() throws Exception {
        String admin = authorization(Role.ADMIN);
        String[] matchIds = {"KR_FIXTURE"};
        when(riot.getSummonerMatches("fixture", 1)).thenReturn(matchIds);

        mvc.perform(post("/import/update-ranker/directly").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk());
        mvc.perform(post("/import/set-statistics/mock-data").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/summoner/search/elasticsearch/reindex").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/summoner/search/benchmark").param("keyword", "fixture")
                        .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/modeling/score/benchmark").param("count", "1")
                        .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/tune/score/benchmark").param("count", "2")
                        .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/tune/learning-data").param("puuid", "fixture")
                        .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/v1/patchnote/riot/cache").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNoContent());

        verify(data).requestRankingUpdate();
        verify(data).run(Resource.MOCK_STATISTICS);
        verify(search).reindexAllSummoners();
        verify(search).benchmark("fixture", 20, 10);
        verify(python).benchmark(1);
        verify(python).benchmark(2);
        verify(riot).getMatchModel(matchIds);
        verify(patchNotes).clearCache();
    }

    @Test
    void keepsRegularSearchAndPatchNoteReadsPublic() throws Exception {
        mvc.perform(get("/api/v1/summoner/search/elasticsearch").param("keyword", "fixture"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/patchnote/riot")).andExpect(status().isOk());

        verify(search).searchWithElasticsearch("fixture", 20);
        verify(patchNotes).findPatchNotes(2026);
    }

    private String authorization(Role role) {
        return "Bearer " + jwt.createToken(principals.get(role));
    }
}
