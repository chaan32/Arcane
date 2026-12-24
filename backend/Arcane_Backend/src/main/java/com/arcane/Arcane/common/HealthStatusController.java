package com.arcane.Arcane.common;

import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.health.Status;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthStatusController {
    private final HealthEndpoint healthEndpoint;

    public HealthStatusController(HealthEndpoint healthEndpoint) {
        this.healthEndpoint = healthEndpoint;
    }

    @GetMapping("/actuator/health")
    public ResponseEntity<HealthStatus> health() {
        Status status = healthEndpoint.health().getStatus();
        HttpStatus httpStatus = Status.DOWN.equals(status) || Status.OUT_OF_SERVICE.equals(status)
                ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.OK;
        return ResponseEntity.status(httpStatus).body(new HealthStatus(status.getCode()));
    }

    public record HealthStatus(String status) {}
}
