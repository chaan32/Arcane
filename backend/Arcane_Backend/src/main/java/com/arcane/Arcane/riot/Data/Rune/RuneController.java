package com.arcane.Arcane.riot.Data.Rune;

import java.util.concurrent.TimeUnit;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import com.arcane.Arcane.riot.Data.Rune.dto.RuneResponseDto;
import com.arcane.Arcane.riot.Data.Rune.dto.RuneTreePathDto;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;


@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/rune")
public class RuneController  {

    private final RuneService runeService;
    // 룬 데이터는 패치마다만 바뀌므로 브라우저가 잠깐 캐시하게 한다
    private static final CacheControl STATIC_DATA = CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic();

    @Operation(summary = "룬 ID로 정보 조회", description = "고유 ID를 사용하여 특정 룬의 상세 정보를 조회합니다.")
    @GetMapping("/{id}")
    public ResponseEntity<RuneResponseDto> getChampInfo(@PathVariable Long id){
        return ResponseEntity.ok().cacheControl(STATIC_DATA).body(runeService.getRuneInfoById(id));
    }

    @Operation(summary = "전체 룬 트리 조회", description = "룬 경로, 슬롯, 룬 목록을 트리 형태로 조회합니다.")
    @GetMapping("/tree")
    public ResponseEntity<List<RuneTreePathDto>> getRuneTree() {
        return ResponseEntity.ok().cacheControl(STATIC_DATA).body(runeService.getRuneTree());
    }

}
