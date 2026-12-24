package com.arcane.Arcane.riot.analysis.controller;

import java.util.concurrent.TimeUnit;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import com.arcane.Arcane.riot.analysis.domain.ChampionTier;
import com.arcane.Arcane.riot.analysis.service.AnalysisQueryService;
import com.arcane.Arcane.web.Statistics.dto.ChampionNameResDto;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Queue;

import static com.arcane.Arcane.riot.analysis.dto.AnalysisResponses.*;

@RestController
@RequestMapping("/api/v1/analysis")
@RequiredArgsConstructor
public class AnalysisController {
    private final AnalysisQueryService analysis;
    // 서버도 60초 캐시하는 데이터라 브라우저도 같은 시간만 캐시한다
    private static final CacheControl ANALYSIS = CacheControl.maxAge(60, TimeUnit.SECONDS).cachePublic();

    @GetMapping("/tier/{position}")
    public ResponseEntity<List<AnalysisTierResponse>> getPositionTier(@PathVariable String position) {
        return ResponseEntity.ok().cacheControl(ANALYSIS).body(analysis.getPositionTier(position));
    }

    @GetMapping("/championDetail/{championName}")
    public ResponseEntity<List<AnalysisChampionDetailResponse>> getChampionDetail(
            @PathVariable String championName
    ) {
        return ResponseEntity.ok().cacheControl(ANALYSIS).body(analysis.getChampionDetail(championName));
    }

    @GetMapping("/champions/all")
    public ResponseEntity<Queue<ChampionNameResDto>> getAllChampionsName() {
        return ResponseEntity.ok().cacheControl(ANALYSIS).body(analysis.getAllChampionsName());
    }

    @GetMapping("/champions")
    public ResponseEntity<List<ChampionPositionStatResponse>> getChampionStats(
            @RequestParam(required = false) String position,
            @RequestParam(required = false) ChampionTier tier
    ) {
        return ResponseEntity.ok().cacheControl(ANALYSIS).body(analysis.getChampionStats(position, tier));
    }

    @GetMapping("/champions/{championId}")
    public ResponseEntity<List<ChampionPositionStatResponse>> getChampionStatsByChampion(
            @PathVariable Long championId
    ) {
        return ResponseEntity.ok().cacheControl(ANALYSIS).body(analysis.getChampionStatsByChampion(championId));
    }
}
