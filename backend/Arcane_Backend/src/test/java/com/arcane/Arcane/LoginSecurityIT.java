package com.arcane.Arcane;

import com.arcane.Arcane.common.Auth.jwt.JwtUtil;
import com.arcane.Arcane.common.Auth.oauth.*;
import com.arcane.Arcane.riot.Data.ChampionInitializer;
import com.arcane.Arcane.web.User.domain.*;
import com.arcane.Arcane.web.User.repository.UserRepository;
import com.arcane.Arcane.web.User.service.UserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfEnvironmentVariable(named = "ARCANE_TEST_ISOLATED_DB", matches = "arcane_verify_[a-z0-9]+")
@SpringBootTest(properties = {"spring.jpa.hibernate.ddl-auto=none", "spring.kafka.listener.auto-startup=false", "spring.kafka.admin.auto-create=false"})
@AutoConfigureMockMvc
class LoginSecurityIT {
    static final String PROVIDER_ID = "local-provider-" + UUID.randomUUID();
    static final com.sun.net.httpserver.HttpServer providerServer = providerServer();

    static com.sun.net.httpserver.HttpServer providerServer() {
        try {
            var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/token", exchange -> respond(exchange, "{\"access_token\":\"fixture-provider-token\",\"token_type\":\"Bearer\",\"expires_in\":3600}"));
            server.createContext("/google/user", exchange -> respond(exchange,
                    "{\"sub\":\"" + PROVIDER_ID + "\",\"email\":\"fixture@example.invalid\",\"name\":\"Fixture\"}"));
            server.createContext("/naver/user", exchange -> respond(exchange,
                    "{\"response\":{\"id\":\"" + PROVIDER_ID + "\",\"email\":\"fixture@example.invalid\",\"nickname\":\"Fixture\"}}"));
            server.start();
            return server;
        } catch (java.io.IOException failure) { throw new IllegalStateException(failure); }
    }

    static void respond(com.sun.net.httpserver.HttpExchange exchange, String json) throws java.io.IOException {
        exchange.getRequestBody().readAllBytes();
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @org.springframework.test.context.DynamicPropertySource
    static void localProviders(org.springframework.test.context.DynamicPropertyRegistry properties) {
        String base = "http://127.0.0.1:" + providerServer.getAddress().getPort();
        for (String provider : List.of("google", "naver")) {
            String prefix = "spring.security.oauth2.client.provider." + provider;
            properties.add(prefix + ".authorization-uri", () -> base + "/authorize");
            properties.add(prefix + ".token-uri", () -> base + "/token");
            properties.add(prefix + ".user-info-uri", () -> base + "/" + provider + "/user");
            properties.add(prefix + ".user-name-attribute", () -> provider.equals("google") ? "sub" : "response");
            properties.add("spring.security.oauth2.client.registration." + provider + ".scope", () -> "profile,email");
        }
    }

    @AfterAll
    static void stopLocalProvider() { providerServer.stop(0); }

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired UserService service;
    @Autowired OAuthHandoff handoff;
    @Autowired OAuth2SuccessHandler success;
    @Autowired JwtUtil jwt;
    @Autowired ObjectMapper mapper;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean ChampionInitializer initializer;
    final List<Long> created = new ArrayList<>();

    @BeforeEach
    void isolatedDatabaseOnly() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(System.getenv("ARCANE_TEST_ISOLATED_DB"));
    }

    @AfterEach
    void cleanup() {
        for (Long id : created) {
            jdbc.update("DELETE FROM oauth_accounts WHERE user_id = ?", id);
            users.deleteById(id);
        }
    }

    User user(Role role) {
        var user = users.saveAndFlush(User.builder().loginId("security-" + UUID.randomUUID())
                .loginPw(encoder.encode("fixture-password")).nickName("보안검증" + UUID.randomUUID().toString().substring(0, 8)).role(role).build());
        created.add(user.getId());
        return user;
    }

    @Test
    void successfulLoginThenRateLimitReturnsRetryAfter() throws Exception {
        var user = user(Role.USER);
        String ip = "198.18." + new SecureRandom().nextInt(255) + "." + new SecureRandom().nextInt(255);
        String good = mapper.writeValueAsString(Map.of("loginId", user.getLoginId(), "loginPw", "fixture-password"));
        mvc.perform(post("/api/v1/user/login").with(r -> { r.setRemoteAddr(ip); return r; })
                .contentType(MediaType.APPLICATION_JSON).content(good)).andExpect(status().isOk()).andExpect(jsonPath("token").isString());
        String bad = mapper.writeValueAsString(Map.of("loginId", user.getLoginId(), "loginPw", "wrong"));
        for (int i = 0; i < 7; i++) {
            mvc.perform(post("/api/v1/user/login").with(r -> { r.setRemoteAddr(ip); return r; })
                    .contentType(MediaType.APPLICATION_JSON).content(bad)).andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/v1/user/login").with(r -> { r.setRemoteAddr(ip); return r; })
                .contentType(MediaType.APPLICATION_JSON).content(good)).andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    @Test
    void revokedAndDemotedTokensFailWhileNewTokensAndOtherUsersWork() throws Exception {
        var admin = user(Role.ADMIN);
        var other = user(Role.USER);
        String old = jwt.createToken(admin);
        mvc.perform(get("/api/v1/tune/access").header("Authorization", "Bearer " + old)).andExpect(status().isNoContent());
        admin.updateRole(Role.USER);
        users.saveAndFlush(admin);
        mvc.perform(get("/api/v1/tune/access").header("Authorization", "Bearer " + old)).andExpect(status().isUnauthorized());
        admin.updateRole(Role.ADMIN);
        admin = users.saveAndFlush(admin);
        mvc.perform(get("/api/v1/tune/access").header("Authorization", "Bearer " + old)).andExpect(status().isUnauthorized());
        String fresh = jwt.createToken(admin);
        mvc.perform(post("/api/v1/user/me/logout-all").header("Authorization", "Bearer " + fresh)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/user/me").header("Authorization", "Bearer " + fresh)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/user/me").header("Authorization", "Bearer " + jwt.createToken(other))).andExpect(status().isOk());
        mvc.perform(post("/api/v1/user/me/logout-all")).andExpect(status().isUnauthorized());
    }

    @Test
    void sameEmailDoesNotMergeProvidersOrAllowStealingAnExistingLink() {
        String suffix = UUID.randomUUID().toString();
        String email = suffix + "@example.invalid";
        var google = service.upsertOAuthUser(OAuthProvider.GOOGLE, "google-" + suffix, email, "이름", null);
        created.add(google.getId());
        var naver = service.upsertOAuthUser(OAuthProvider.NAVER, "naver-" + suffix, email, "이름", null);
        created.add(naver.getId());
        assertThat(google.getId()).isNotEqualTo(naver.getId());
        assertThat(service.upsertOAuthUser(OAuthProvider.GOOGLE, "google-" + suffix, email, "이름", null).getId()).isEqualTo(google.getId());
        assertThatThrownBy(() -> service.linkOAuthAccount(naver.getLoginId(), OAuthProvider.GOOGLE, "google-" + suffix, email, "이름", null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void bothProvidersRedirectWithSingleUseProofBoundCodeInsteadOfToken() throws Exception {
        var user = user(Role.USER);
        for (var provider : List.of(OAuthProvider.GOOGLE, OAuthProvider.NAVER)) {
            String verifier = randomProof();
            var request = request(verifier);
            var response = new MockHttpServletResponse();
            var principal = new ArcaneOAuth2User(user, provider, Map.of());
            success.onAuthenticationSuccess(request, response,
                    new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
            assertThat(response.getRedirectedUrl()).contains("#code=").doesNotContain("token=", "loginId=", "role=");
            assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
            assertThat(request.getSession(false)).isNull();
            String code = response.getRedirectedUrl().split("#code=")[1];
            mvc.perform(post("/api/v1/user/oauth/exchange").contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(Map.of("code", code, "verifier", randomProof()))))
                    .andExpect(status().isUnauthorized());
            var exchange = mvc.perform(post("/api/v1/user/oauth/exchange").contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(Map.of("code", code, "verifier", verifier))))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("provider").value(provider.name().toLowerCase(Locale.ROOT))).andReturn();
            String token = mapper.readTree(exchange.getResponse().getContentAsString()).path("token").asText();
            mvc.perform(get("/api/v1/user/me").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
            mvc.perform(post("/api/v1/user/oauth/exchange").contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(Map.of("code", code, "verifier", verifier)))).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void bothProvidersCompleteAuthorizationCallbackAndExchangeThroughTheSecurityFilterChain() throws Exception {
        for (String provider : List.of("google", "naver")) {
            String verifier = randomProof();
            String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
            var start = mvc.perform(get("/oauth2/authorization/" + provider).param("arcane_challenge", challenge))
                    .andExpect(status().is3xxRedirection()).andReturn();
            var session = (org.springframework.mock.web.MockHttpSession) start.getRequest().getSession(false);
            String state = org.springframework.web.util.UriComponentsBuilder.fromUriString(start.getResponse().getRedirectedUrl())
                    .build().getQueryParams().getFirst("state");
            state = java.net.URLDecoder.decode(state, StandardCharsets.UTF_8);
            var callback = mvc.perform(get("/login/oauth2/code/" + provider).session(session)
                    .param("code", "fixture-authorization-code").param("state", state))
                    .andExpect(status().is3xxRedirection()).andReturn();
            String target = callback.getResponse().getRedirectedUrl();
            assertThat(target).contains("#code=").doesNotContain("token=", "error=");
            String code = target.split("#code=")[1];
            var result = mvc.perform(post("/api/v1/user/oauth/exchange").contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(Map.of("code", code, "verifier", verifier))))
                    .andExpect(status().isOk()).andExpect(jsonPath("provider").value(provider)).andReturn();
            var body = mapper.readTree(result.getResponse().getContentAsString());
            created.add(body.path("userId").asLong());
            mvc.perform(get("/api/v1/user/me").header("Authorization", "Bearer " + body.path("token").asText()))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void concurrentExchangeAllowsExactlyOneWinner() throws Exception {
        var user = user(Role.USER);
        String verifier = randomProof();
        String code = handoff.issue(request(verifier), new ArcaneOAuth2User(user, OAuthProvider.GOOGLE, Map.of()));
        try (var executor = Executors.newFixedThreadPool(8)) {
            var gate = new CountDownLatch(1);
            var tasks = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < 8; i++) tasks.add(executor.submit(() -> {
                gate.await();
                try { handoff.exchange(code, verifier); return true; }
                catch (org.springframework.web.server.ResponseStatusException expected) {
                    assertThat(expected.getStatusCode().value()).isEqualTo(401);
                    return false;
                }
            }));
            gate.countDown();
            int winners = 0;
            for (var task : tasks) if (task.get(10, TimeUnit.SECONDS)) winners++;
            assertThat(winners).isEqualTo(1);
        }
    }

    MockHttpServletRequest request(String verifier) throws Exception {
        var request = new MockHttpServletRequest();
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256")
                .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        request.setParameter("arcane_challenge", challenge);
        request.setParameter("state", "fixture-state");
        handoff.bindChallenge(request, OAuth2AuthorizationRequest.authorizationCode().authorizationUri("https://example.invalid/oauth")
                .clientId("fixture").state("fixture-state").build());
        return request;
    }

    String randomProof() {
        byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
