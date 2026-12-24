package com.arcane.Arcane.riot.summoner.controller.v1;

import com.arcane.Arcane.common.Exception.RiotAPI.CannotFoundSummoner;
import com.arcane.Arcane.riot.Match.dto.v3.MatchInfoResDto;
import com.arcane.Arcane.riot.summoner.dto.MatchRefreshResponse.QueuedRefresh;
import com.arcane.Arcane.riot.summoner.dto.MatchRefreshResponse.RefreshStatus;
import com.arcane.Arcane.riot.summoner.service.MatchRefreshService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/summoner/matches")
@RequiredArgsConstructor
public class MatchRefreshController {
    private final MatchRefreshService refresh;

    @GetMapping("/stored")
    public ResponseEntity<List<MatchInfoResDto>> stored(@RequestParam String gameName, @RequestParam String tagLine) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(refresh.stored(gameName, tagLine));
    }

    @PostMapping("/refresh")
    public ResponseEntity<QueuedRefresh> enqueue(@RequestParam String gameName, @RequestParam String tagLine)
            throws CannotFoundSummoner {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(refresh.enqueue(gameName, tagLine));
    }

    @GetMapping("/refresh/{jobId}")
    public ResponseEntity<RefreshStatus> status(@PathVariable UUID jobId) {
        return refresh.status(jobId)
                .map(status -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(status))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

}
