package com.arcane.worker.common;

import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

@Configuration
public class WorkerHttpConfig {
    @Bean
    public RestTemplate workerRestTemplate(RestTemplateBuilder builder) {
        // Uvicorn serves HTTP/1.1. The JDK client's h2c upgrade can lose the POST body.
        return builder.requestFactory(SimpleClientHttpRequestFactory.class)
                .connectTimeout(Duration.ofSeconds(5))
                .readTimeout(Duration.ofSeconds(15))
                .build();
    }
}
