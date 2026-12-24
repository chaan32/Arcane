package com.arcane.Arcane;

import com.arcane.Arcane.common.Auth.jwt.JwtUtil;
import com.arcane.Arcane.riot.Data.ChampionInitializer;
import com.arcane.Arcane.web.User.domain.Role;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.TestInstance;
import com.arcane.Arcane.web.User.domain.User;
import com.arcane.Arcane.web.User.repository.UserRepository;
import java.util.EnumMap;
import java.util.UUID;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "ARCANE_TEST_ISOLATED_DB", matches = "arcane_verify_[a-z0-9]+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1",
        "management.server.port=0",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.kafka.listener.auto-startup=false",
        "spring.kafka.admin.auto-create=false",
        "management.health.elasticsearch.enabled=false",
        "management.health.mail.enabled=false"
})
@AutoConfigureObservability(tracing = false)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ManagementEndpointIsolationIT {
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

    @LocalServerPort int apiPort;
    @LocalManagementPort int managementPort;
    @Autowired JwtUtil jwt;
    @Autowired ObjectMapper mapper;
    @MockitoBean ChampionInitializer championInitializer;

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Test
    void exposesStatusOnlyOnApiAndScrapesPrometheusOnlyOnManagementPort() throws Exception {
        assertThat(apiPort).isNotEqualTo(managementPort);
        var health = get(apiPort, "/actuator/health", null);
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(health.body())).isEqualTo(mapper.createObjectNode().put("status", "UP"));

        assertThat(get(apiPort, "/actuator/prometheus", null).statusCode()).isEqualTo(401);
        var prometheus = get(managementPort, "/actuator/prometheus", null);
        assertThat(prometheus.statusCode()).isEqualTo(200);
        assertThat(prometheus.body()).contains("jvm_memory_used_bytes");
    }

    @Test
    void restrictsManagementDiscoveryAndDetailsToAdministrators() throws Exception {
        for (String path : List.of("/actuator", "/actuator/info", "/actuator/metrics")) {
            assertThat(get(managementPort, path, null).statusCode()).isEqualTo(401);
            assertThat(get(managementPort, path, Role.USER).statusCode()).isEqualTo(403);
            assertThat(get(managementPort, path, Role.ADMIN).statusCode()).isEqualTo(200);
        }
    }

    @Test
    void disablesSwaggerByDefault() throws Exception {
        for (String path : List.of("/swagger-ui.html", "/swagger-ui/index.html", "/v3/api-docs", "/v3/api-docs.yaml")) {
            assertThat(get(apiPort, path, null).statusCode()).isEqualTo(401);
            assertThat(get(apiPort, path, Role.ADMIN).statusCode()).isEqualTo(403);
        }
    }

    private HttpResponse<String> get(int port, String path, Role role) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
        if (role != null) {
            request.header("Authorization", "Bearer " + jwt.createToken(principals.get(role)));
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
