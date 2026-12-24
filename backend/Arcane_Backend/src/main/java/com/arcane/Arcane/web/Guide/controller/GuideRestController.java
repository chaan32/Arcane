package com.arcane.Arcane.web.Guide.controller;

import com.arcane.Arcane.common.Exception.Normal.CannotFoundChampion;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundGuide;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundUser;
import com.arcane.Arcane.riot.Data.Champion.ChampionService;
import com.arcane.Arcane.web.Guide.dto.GuideDto;
import com.arcane.Arcane.web.Guide.dto.GuideSearchDto;
import com.arcane.Arcane.web.Guide.service.GuideSearchService;
import com.arcane.Arcane.web.Guide.service.GuideService;
import com.arcane.Arcane.web.User.domain.User;
import com.arcane.Arcane.web.User.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;

@RestController
@RequestMapping("/api/v1/guides")
@RequiredArgsConstructor
public class GuideRestController {
    private final GuideService guideService;
    private final GuideSearchService searchService;
    private final UserService userService;
    private final ChampionService championService;

    @GetMapping
    public List<GuideDto.GuideListResponseDto> list(@RequestParam(required = false) Long championId)
            throws CannotFoundChampion {
        if (championId != null && championService.getChampionById(championId).isEmpty()) {
            throw new CannotFoundChampion("해당 챔피언을 찾을 수 없습니다.");
        }
        return guideService.list(championId);
    }

    @GetMapping("/page")
    public GuideDto.GuidePageResponse listPage(@RequestParam(required = false) Long championId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size)
            throws CannotFoundChampion {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("page는 0 이상, size는 1~100이어야 합니다.");
        }
        if (championId != null && championService.getChampionById(championId).isEmpty()) {
            throw new CannotFoundChampion("해당 챔피언을 찾을 수 없습니다.");
        }
        return guideService.listPage(championId, page, size);
    }

    @GetMapping("/{id}")
    public GuideDto.GuideResponseDto get(@PathVariable Long id) throws CannotFoundGuide {
        return guideService.getDetail(id);
    }

    @GetMapping("/search")
    public GuideSearchDto.GuideSearchResponse search(@RequestParam String keyword,
            @RequestParam(defaultValue = "elasticsearch") Engine engine,
            @RequestParam(defaultValue = "20") int limit) {
        return engine == Engine.database ? searchService.searchWithDatabase(keyword, limit)
                : searchService.searchWithElasticsearch(keyword, limit);
    }

    @PostMapping
    public ResponseEntity<GuideDto.GuideUploadResponseDto> create(
            @AuthenticationPrincipal String loginId, @Valid @RequestBody GuideDto.GuideRequest request)
            throws CannotFoundUser, CannotFoundChampion {
        if (request.getChampionId() == null) {
            throw new IllegalArgumentException("챔피언을 선택해 주세요.");
        }
        var champion = championService.getChampionById(request.getChampionId())
                .orElseThrow(() -> new CannotFoundChampion("해당 챔피언을 찾을 수 없습니다."));
        var guide = guideService.save(request, author(loginId), champion);
        var location = ServletUriComponentsBuilder.fromCurrentRequestUri().path("/{id}").buildAndExpand(guide.getId());
        return ResponseEntity.created(location.toUri()).body(guide);
    }

    @PatchMapping("/{id}")
    public GuideDto.GuideResponseDto edit(@PathVariable Long id, @AuthenticationPrincipal String loginId,
            @Valid @RequestBody GuideDto.GuideRequest request) throws CannotFoundGuide, CannotFoundUser {
        return guideService.edit(id, request, author(loginId));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, @AuthenticationPrincipal String loginId)
            throws CannotFoundGuide, CannotFoundUser {
        guideService.deleteById(id, author(loginId));
        return ResponseEntity.noContent().build();
    }

    private User author(String loginId) throws CannotFoundUser {
        return userService.findByLoginId(loginId)
                .orElseThrow(() -> new CannotFoundUser("해당 유저 정보를 찾을 수 없습니다."));
    }

    public enum Engine { database, elasticsearch }
}
