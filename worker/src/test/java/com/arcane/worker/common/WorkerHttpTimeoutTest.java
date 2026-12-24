package com.arcane.worker.common;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import org.springframework.web.client.ResourceAccessException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class WorkerHttpTimeoutTest {
    @Test
    void stopsWaitingForAnUpstreamThatNeverSendsAResponse() throws Exception {
        var release = new CountDownLatch(1);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/slow", exchange -> {
            try { release.await(); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            finally { exchange.close(); }
        });
        server.start();
        try {
            var http = new WorkerHttpConfig().workerRestTemplate(new org.springframework.boot.web.client.RestTemplateBuilder());
            assertTimeoutPreemptively(Duration.ofSeconds(19), () ->
                    assertThatThrownBy(() -> http.getForObject("http://127.0.0.1:" + server.getAddress().getPort() + "/slow", String.class))
                            .isInstanceOf(ResourceAccessException.class));
        } finally {
            release.countDown();
            server.stop(0);
        }
    }
}
