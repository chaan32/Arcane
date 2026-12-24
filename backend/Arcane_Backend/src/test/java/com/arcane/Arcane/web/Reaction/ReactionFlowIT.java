package com.arcane.Arcane.web.Reaction;

import com.arcane.Arcane.riot.Data.ChampionInitializer;
import com.arcane.Arcane.web.Guide.service.GuideService;
import com.arcane.Arcane.web.User.domain.User;
import com.arcane.Arcane.web.User.domain.Role;
import com.arcane.Arcane.web.User.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "ARCANE_TEST_ISOLATED_DB", matches = "arcane_verify_[a-z0-9]+")
@SpringBootTest(properties = {"spring.jpa.hibernate.ddl-auto=update",
        "spring.kafka.listener.auto-startup=false", "spring.kafka.admin.auto-create=false"})
@AutoConfigureMockMvc
class ReactionFlowIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @MockitoBean ChampionInitializer championInitializer;
    @MockitoBean GuideService guides;

    @Test
    void concurrentGuestReactionsAcrossOldAndNewEndpointsIncrementOnce() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(System.getenv("ARCANE_TEST_ISOLATED_DB"));
        var issued = mvc.perform(post("/api/v1/reactions/visitor")).andExpect(status().isOk()).andReturn();
        String token = json.readTree(issued.getResponse().getContentAsString()).path("token").asText();
        mvc.perform(post("/api/v1/guides/41/reactions")
                .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"LIKE\"}"))
                .andExpect(status().isPreconditionRequired());

        try (var pool = Executors.newFixedThreadPool(2)) {
            var canonical = pool.submit(() -> mvc.perform(post("/api/v1/guides/41/reactions")
                            .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"LIKE\"}")
                            .header("X-Reaction-Token", token)).andReturn().getResponse().getStatus());
            var legacy = pool.submit(() -> mvc.perform(post("/api/v1/strategy/detail/41/dislikes")
                            .header("X-Reaction-Token", token)).andReturn().getResponse().getStatus());
            assertThat(java.util.List.of(canonical.get(10, TimeUnit.SECONDS), legacy.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200,409);
        }
        verify(guides, times(1)).react(eq(41L), anyBoolean());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reaction_claim WHERE claim_key LIKE 'GUIDE:41:%'", Integer.class)).isEqualTo(1);
    }

    @Test
    void missingTargetRollsBackAndExistingPatchNoteAndCommentIncrementOnce() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(System.getenv("ARCANE_TEST_ISOLATED_DB"));
        long author = users.saveAndFlush(User.builder().loginId("reaction-test-author").role(Role.USER).build()).getId();
        jdbc.update("INSERT INTO patch_note (id, content, title, views, likes, dislikes, user_id) VALUES (42,'body','title',0,0,0,?)", author);
        jdbc.update("INSERT INTO comment (id, content, likes, dislikes, user_id, patch_note_id) VALUES (43,'body',0,0,?,42)", author);
        var issued = mvc.perform(post("/api/v1/reactions/visitor")).andExpect(status().isOk()).andReturn();
        String token = json.readTree(issued.getResponse().getContentAsString()).path("token").asText();

        mvc.perform(post("/api/v1/patchnote/show/44/likes").header("X-Reaction-Token", token)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reaction_claim WHERE claim_key LIKE 'PATCH_NOTE:44:%'", Integer.class)).isZero();
        for (String path : java.util.List.of("/api/v1/patch-notes/42/reactions", "/api/v1/comments/43/reactions")) {
            mvc.perform(post(path).header("X-Reaction-Token", token).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"type\":\"LIKE\"}")).andExpect(status().isOk());
            mvc.perform(post(path).header("X-Reaction-Token", token).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"type\":\"DISLIKE\"}")).andExpect(status().isConflict());
        }
        assertThat(jdbc.queryForObject("SELECT likes FROM patch_note WHERE id=42", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT likes FROM comment WHERE id=43", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT dislikes FROM comment WHERE id=43", Integer.class)).isZero();
    }
}
