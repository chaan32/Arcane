package com.arcane.Arcane.riot.summoner.service;

import com.arcane.Arcane.common.Exception.RiotAPI.CannotFoundSummoner;
import com.arcane.Arcane.riot.Match.dto.v3.MatchInfoResDto;
import com.arcane.Arcane.riot.summoner.dto.MatchRefreshResponse.QueuedRefresh;
import com.arcane.Arcane.riot.summoner.dto.MatchRefreshResponse.RefreshStatus;
import com.arcane.Arcane.riot.summoner.repository.SummonerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MatchRefreshService {
    private final SummonerService summoners;
    private final SummonerRepository repository;
    private final MatchRefreshJobs jobs;

    public List<MatchInfoResDto> stored(String gameName, String tagLine) {
        return repository.findSummonerByTrimmedGameNameAndTagLine(gameName.replace(" ", ""), tagLine)
                .map(summoners::getStoredMatchHistory).orElseGet(List::of);
    }

    public QueuedRefresh enqueue(String gameName, String tagLine) throws CannotFoundSummoner {
        var summoner = summoners.resolveSummoner(gameName, tagLine);
        var matches = summoners.getStoredMatchHistory(summoner);
        return new QueuedRefresh(jobs.enqueue(summoner.getId()), matches);
    }

    public Optional<RefreshStatus> status(UUID jobId) {
        var job = jobs.status(jobId);
        if (job == null) return Optional.empty();

        var completed = job.status() == MatchRefreshJobs.Status.COMPLETED
                ? repository.findById(job.summonerId()).orElse(null) : null;
        return Optional.of(completed == null
                ? new RefreshStatus(job.status(), List.of(), null)
                : new RefreshStatus(job.status(), summoners.getStoredMatchHistory(completed), completed.getMatchRefreshedAt()));
    }
}
