package com.arcane.Arcane.web.Admin.dto;

import java.time.Instant;
import java.util.List;

public record ServiceReadiness(Instant checkedAt, List<Service> services) {
    public enum Role { API, WORKER, GATEWAY, AI }
    public enum Status { READY, DEGRADED, NOT_READY, UNREACHABLE, NOT_CONFIGURED }

    public record Service(Role role, Status status, String message) {}
}
