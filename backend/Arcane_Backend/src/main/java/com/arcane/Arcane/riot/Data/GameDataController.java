package com.arcane.Arcane.riot.Data;

import com.arcane.Arcane.riot.Data.GameDataOperations.Resource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Locale;

@Slf4j
@RestController
@RequiredArgsConstructor
public class GameDataController {
    private final GameDataOperations operations;

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/api/v1/admin/data-imports/{resource}")
    public ImportResult runImport(@PathVariable String resource) {
        Resource selected;
        try {
            selected = Resource.valueOf(resource.replace('-', '_').toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknownResource) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "지원하는 데이터 작업을 찾을 수 없습니다.");
        }

        return executeImport(selected);
    }

    private ImportResult executeImport(Resource selected) {
        try {
            operations.run(selected);
            return new ImportResult(selected.name().toLowerCase(Locale.ROOT).replace('_', '-'), "COMPLETED");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "데이터 가져오기 작업이 중단됐습니다.");
        } catch (IOException | RuntimeException failure) {
            log.warn("Game data import failed. resource={}", selected, failure);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "데이터 가져오기 작업에 실패했습니다.");
        }
    }

    @GetMapping("/api/v1/game-data/patch-version")
    public org.springframework.http.ResponseEntity<PatchVersion> patchVersion(@RequestParam(defaultValue = "false") boolean live) {
        String version = operations.patchVersion(live);
        if (version == null || version.isBlank()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "패치 버전 정보가 아직 없습니다.");
        }
        // 저장된 버전은 잠깐 캐시해도 되지만 live=true는 항상 새로 확인한다
        var response = org.springframework.http.ResponseEntity.ok();
        if (!live) {
            response.cacheControl(org.springframework.http.CacheControl.maxAge(5, java.util.concurrent.TimeUnit.MINUTES).cachePublic());
        }
        return response.body(new PatchVersion(version));
    }

    public record ImportResult(String resource, String status) {}
    public record PatchVersion(String version) {}

    @io.swagger.v3.oas.annotations.Hidden
    @PostMapping("/import/champion")
    public ImportResult importChampions() {
        return executeImport(Resource.CHAMPIONS);
    }

    @io.swagger.v3.oas.annotations.Hidden
    @PostMapping("/import/rune")
    public ImportResult importRunes() {
        return executeImport(Resource.RUNES);
    }

    @io.swagger.v3.oas.annotations.Hidden
    @PostMapping("/import/spell")
    public ImportResult importSpells() {
        return executeImport(Resource.SPELLS);
    }

    @io.swagger.v3.oas.annotations.Hidden
    @PostMapping("/import/iconAndLevel")
    public ImportResult divisionRequest() {
        return executeImport(Resource.RANKER_PROFILES);
    }

    @io.swagger.v3.oas.annotations.Hidden
    @PostMapping("/import/store-rankers/challenger")
    public ImportResult storeRankers() {
        return executeImport(Resource.CHALLENGER);
    }

    @io.swagger.v3.oas.annotations.Hidden
    @PostMapping("/import/store-rankers/grandmaster")
    public ImportResult storeRankersG() {
        return executeImport(Resource.GRANDMASTER);
    }

    @io.swagger.v3.oas.annotations.Hidden
    @PostMapping("/import/store-rankers/master")
    public ImportResult storeRankersM() {
        return executeImport(Resource.MASTER);
    }

    @io.swagger.v3.oas.annotations.Hidden
    @PostMapping("/import/update-ranker/directly")
    public RankingRequest updateRankingDirect() {
        String jobId = operations.requestRankingUpdate();
        return new RankingRequest(jobId == null ? "SKIPPED" : "QUEUED", jobId);
    }

    @io.swagger.v3.oas.annotations.Hidden
    @PostMapping("/import/set-statistics/mock-data")
    public ImportResult setMock() {
        return executeImport(Resource.MOCK_STATISTICS);
    }

    @io.swagger.v3.oas.annotations.Hidden
    @GetMapping("/import/get/current-patchVersion/direct")
    public PatchVersion getPatchVersion() {
        return patchVersion(true).getBody();
    }

    @io.swagger.v3.oas.annotations.Hidden
    @GetMapping("/import/get/current-patchVersion")
    public PatchVersion getPatchVersionFromRedis() {
        return patchVersion(false).getBody();
    }

    public record RankingRequest(String status, String jobId) {}
}
