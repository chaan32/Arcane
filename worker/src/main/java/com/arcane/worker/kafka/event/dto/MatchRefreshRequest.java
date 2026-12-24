package com.arcane.worker.kafka.event.dto;

import java.util.UUID;

public record MatchRefreshRequest(UUID jobId, long summonerId, int attempt) {}
