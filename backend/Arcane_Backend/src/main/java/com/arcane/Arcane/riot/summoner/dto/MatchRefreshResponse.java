package com.arcane.Arcane.riot.summoner.dto;

import com.arcane.Arcane.riot.Match.dto.v3.MatchInfoResDto;
import com.arcane.Arcane.riot.summoner.service.MatchRefreshJobs;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class MatchRefreshResponse {
    private MatchRefreshResponse() {}

    public record QueuedRefresh(UUID jobId, List<MatchInfoResDto> matches) {}
    public record RefreshStatus(MatchRefreshJobs.Status status, List<MatchInfoResDto> matches, Instant refreshedAt) {}
}
