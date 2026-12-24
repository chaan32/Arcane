package com.arcane.Arcane.web.Admin.service;

import com.arcane.Arcane.web.Admin.dto.ServiceReadiness;
import com.arcane.Arcane.web.Admin.dto.ServiceReadiness.Role;
import com.arcane.Arcane.web.Admin.dto.ServiceReadiness.Service;
import com.arcane.Arcane.web.Admin.dto.ServiceReadiness.Status;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@org.springframework.stereotype.Service
public class ServiceReadinessService {
    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(2);
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    private final ObjectMapper mapper;
    private final ApplicationAvailability availability;
    private final String workerBaseUrl;
    private final String gatewayBaseUrl;
    private final String aiBaseUrl;

    public ServiceReadinessService(ObjectMapper mapper, ApplicationAvailability availability,
            @Value("${arcane.admin.worker-base-url:http://127.0.0.1:7749}") String workerBaseUrl,
            @Value("${arcane.admin.gateway-base-url:http://127.0.0.1:8090}") String gatewayBaseUrl,
            @Value("${modeling.python-url:}") String aiBaseUrl) {
        this.mapper = mapper;
        this.availability = availability;
        this.workerBaseUrl = workerBaseUrl;
        this.gatewayBaseUrl = gatewayBaseUrl;
        this.aiBaseUrl = aiBaseUrl;
    }

    public ServiceReadiness check() {
        var worker = probe(Role.WORKER, workerBaseUrl, "/actuator/health/readiness");
        var gateway = probe(Role.GATEWAY, gatewayBaseUrl, "/health");
        var ai = probe(Role.AI, aiBaseUrl, "/health");
        Service api = availability.getReadinessState() == ReadinessState.ACCEPTING_TRAFFIC
                ? new Service(Role.API, Status.READY, "API가 요청을 받고 있습니다.")
                : new Service(Role.API, Status.NOT_READY, "API가 요청을 받을 준비를 하는 중입니다.");
        List<Service> services = List.of(api, worker.join(), gateway.join(), ai.join());
        return new ServiceReadiness(Instant.now(), services);
    }

    private CompletableFuture<Service> probe(Role role, String baseUrl, String path) {
        if (baseUrl.isBlank()) {
            return CompletableFuture.completedFuture(new Service(role, Status.NOT_CONFIGURED, "상태 확인 주소가 설정되지 않았습니다."));
        }

        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(baseUrl.replaceAll("/+$", "") + path))
                    .timeout(PROBE_TIMEOUT).GET().build();
        } catch (IllegalArgumentException invalidUrl) {
            return CompletableFuture.completedFuture(new Service(role, Status.NOT_CONFIGURED, "상태 확인 주소가 올바르지 않습니다."));
        }

        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .orTimeout(PROBE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
                .handle((response, failure) -> failure == null ? interpret(role, response)
                        : new Service(role, Status.UNREACHABLE, "서버에 연결할 수 없거나 응답 시간이 초과되었습니다."));
    }

    private Service interpret(Role role, HttpResponse<String> response) {
        if (role == Role.WORKER && response.statusCode() == 404) {
            return new Service(role, Status.DEGRADED, "Worker가 연결됐지만 전적 갱신 준비 상태를 제공하지 않습니다.");
        }
        try {
            JsonNode payload = mapper.readTree(response.body());
            if (payload == null || !payload.isObject()) {
                return new Service(role, Status.NOT_READY, "서버 상태 응답을 해석할 수 없습니다.");
            }
            if (role == Role.WORKER) {
                if (response.statusCode() == 200 && "UP".equals(payload.path("status").asText())) {
                    return new Service(role, Status.READY, "Worker가 Kafka 전적 갱신 작업을 받을 준비가 됐습니다.");
                }
                JsonNode listener = payload.path("components").path("matchRefresh").path("details").path("reason");
                String message = switch (listener.asText()) {
                    case "WAITING_FOR_PARTITION" -> "Worker가 전적 갱신용 파티션을 기다리고 있습니다.";
                    case "LISTENER_STOPPED" -> "Worker의 전적 갱신 소비자가 실행 중이 아닙니다.";
                    default -> "Worker의 Kafka, DB 또는 Redis 준비 상태를 확인해 주세요.";
                };
                return new Service(role, Status.NOT_READY, message);
            }
            if (role == Role.GATEWAY && response.statusCode() == 200 && "ready".equals(payload.path("message").asText())) {
                return new Service(role, Status.READY, "Riot Match Gateway가 요청을 받고 있습니다.");
            }
            if (role == Role.AI && response.statusCode() == 200 && "ok".equals(payload.path("status").asText())) {
                if (payload.path("model_loaded").asBoolean()) {
                    return new Service(role, Status.READY, "회귀 모델이 로드되어 HTTP 추론을 받을 수 있습니다.");
                }
                return new Service(role, Status.DEGRADED, "회귀 모델이 로드되지 않아 기본 점수 계산을 사용합니다.");
            }
            return new Service(role, Status.NOT_READY, "상태 확인 요청에 정상 응답이 오지 않았습니다.");
        } catch (IOException invalidResponse) {
            return new Service(role, Status.NOT_READY, "서버 상태 응답을 해석할 수 없습니다.");
        }
    }
}
