package com.arcane.Arcane.riot.Data.Champion.controller;


import java.util.concurrent.TimeUnit;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import com.arcane.Arcane.riot.Data.Champion.ChampionService;
import com.arcane.Arcane.riot.Data.Champion.dto.ChampionReturnDto;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;



@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/champion")
public class ChampionController {

    private final ChampionService championService;
    // 챔피언 정보는 패치마다만 바뀌므로 브라우저가 잠깐 캐시하게 한다
    private static final CacheControl STATIC_DATA = CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic();

    @Operation(summary = "챔피언 ID로 정보 조회", description = "고유 ID를 사용하여 특정 챔피언의 상세 정보를 조회합니다.")
    @GetMapping("/id/{id}")
    public ResponseEntity<ChampionReturnDto> getChampInfo(@PathVariable Long id){
        return ResponseEntity.ok().cacheControl(STATIC_DATA).body(championService.getChampionInfoDto(id));
    }
    @Operation(summary = "챔피언 영문명으로 정보 조회", description = "영문 이름을 사용하여 특정 챔피언의 상세 정보를 조회합니다.")
    @GetMapping("/name/{nameEn}")
    public ResponseEntity<ChampionReturnDto> getChampInfoByName(@PathVariable String nameEn){
        return ResponseEntity.ok().cacheControl(STATIC_DATA).body(championService.getChampionInfoDtoByName(nameEn));
    }
}
