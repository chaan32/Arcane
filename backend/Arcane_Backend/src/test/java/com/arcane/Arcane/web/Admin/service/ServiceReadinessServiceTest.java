package com.arcane.Arcane.web.Admin.service;

import com.arcane.Arcane.web.Admin.dto.ServiceReadiness.Role;
import com.arcane.Arcane.web.Admin.dto.ServiceReadiness.Service;
import com.arcane.Arcane.web.Admin.dto.ServiceReadiness.Status;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ServiceReadinessServiceTest {
    @Test
    void separatesWorkerReadinessFromConnectionAndAiFallback() throws IOException {
        HttpServer worker = localServer();
        HttpServer ai = localServer();
        AtomicBoolean workerAssigned = new AtomicBoolean();
        worker.createContext("/actuator/health/readiness", exchange -> {
            if (workerAssigned.get()) {
                respond(exchange, 200, "{\"status\":\"UP\"}");
            } else {
                respond(exchange, 503, """
                        {"status":"OUT_OF_SERVICE","components":{
                          "matchRefresh":{"details":{"reason":"WAITING_FOR_PARTITION"}}
                        }}
                        """);
            }
        });
        ai.createContext("/health", exchange -> respond(exchange, 200, "{\"status\":\"ok\",\"model_loaded\":false}"));
        worker.start();
        ai.start();
        try {
            var availability = mock(ApplicationAvailability.class);
            when(availability.getReadinessState()).thenReturn(ReadinessState.ACCEPTING_TRAFFIC);
            var readiness = new ServiceReadinessService(new ObjectMapper(), availability, url(worker), "", url(ai));

            List<Service> services = readiness.check().services();
            assertThat(services).extracting(Service::role).containsExactly(Role.API, Role.WORKER, Role.GATEWAY, Role.AI);
            assertThat(services).extracting(Service::status)
                    .containsExactly(Status.READY, Status.NOT_READY, Status.NOT_CONFIGURED, Status.DEGRADED);
            assertThat(services.get(1).message()).contains("파티션");

            workerAssigned.set(true);
            assertThat(readiness.check().services().get(1).status()).isEqualTo(Status.READY);
            worker.stop(0);
            assertThat(readiness.check().services().get(1).status()).isEqualTo(Status.UNREACHABLE);
        } finally {
            worker.stop(0);
            ai.stop(0);
        }
    }

    private HttpServer localServer() throws IOException {
        return HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    }

    private String url(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private void respond(HttpExchange request, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        request.getResponseHeaders().set("Content-Type", "application/json");
        request.sendResponseHeaders(status, bytes.length);
        try (var response = request.getResponseBody()) {
            response.write(bytes);
        }
    }
}
