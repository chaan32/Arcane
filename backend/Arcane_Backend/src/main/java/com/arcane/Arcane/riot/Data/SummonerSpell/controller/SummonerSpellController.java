package com.arcane.Arcane.riot.Data.SummonerSpell.controller;

import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import com.arcane.Arcane.riot.Data.SummonerSpell.dto.SummonerSpellView;
import com.arcane.Arcane.riot.Data.SummonerSpell.SummonerSpellService;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/summoner-spell")
public class SummonerSpellController {
    private final SummonerSpellService summonerSpellService;

    // 소환사 주문은 패치마다만 바뀌므로 브라우저가 잠깐 캐시하게 한다
    private static final CacheControl STATIC_DATA = CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic();

    @Operation(summary = "소환사 주문 일괄 조회", description = "ids(쉼표로 구분)에 해당하는 소환사 주문을 한 번에 조회합니다. ids를 생략하면 전체를 반환합니다.")
    @GetMapping
    public ResponseEntity<List<SummonerSpellView>> getSpells(@RequestParam(required = false) List<Long> ids) {
        if (ids != null && ids.size() > 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "한 번에 조회할 수 있는 주문은 50개까지입니다.");
        }
        return ResponseEntity.ok().cacheControl(STATIC_DATA).body(summonerSpellService.findSpells(ids));
    }

    @Operation(summary = "소환사 주문 ID로 정보 조회", description = "고유 ID를 사용하여 특정 소환사 주문 정보를 조회합니다.")
    @GetMapping("/{id}")
    public ResponseEntity<SummonerSpellView> getSpell(@PathVariable Long id) {
        var spell = summonerSpellService.findSpell(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "소환사 주문을 찾을 수 없습니다."));
        return ResponseEntity.ok().cacheControl(STATIC_DATA).body(spell);
    }
}
