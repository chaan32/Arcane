package com.arcane.Arcane.model.controller;

import com.arcane.Arcane.common.Exception.RiotAPI.CannotFoundSummoner;
import com.arcane.Arcane.model.dto.AiScoreBenchmarkResponse;
import com.arcane.Arcane.model.service.PythonService;
import com.arcane.Arcane.riot.RiotInform.service.RiotApiService;
import com.arcane.Arcane.model.dto.MatchModelDto;
import com.arcane.Arcane.model.dto.ScoreSubmission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.ModelAndView;

import java.util.List;

@RestController
@RequestMapping("/api/v1/tune")
@RequiredArgsConstructor
@Slf4j
public class ForExternalServerController {

    private final RiotApiService riotApiService;
    private final PythonService pythonService;


    @GetMapping("/access")
    public ResponseEntity<Void> verifyAccess() {
        return ResponseEntity.noContent().build();
    }

    // 1. 이 주소를 호출하면 화면으로 바로 이동합니다.
    @GetMapping("/learning")
    public ModelAndView learning(@RequestParam String puuid) {
        // 브라우저에게 "static/tune.html" 페이지로 가라고 명령 (puuid 포함)
        return new ModelAndView("redirect:/tune.html", "puuid", puuid);
    }

    // 2. 이동한 html 화면에서 데이터를 요청할 때 사용하는 API
    @GetMapping("/learning-data")
    public List<MatchModelDto> getLearningData(@RequestParam String puuid) throws CannotFoundSummoner {
        // 20개 매치 데이터를 가져와서 반환
        String[] matchIds = riotApiService.getSummonerMatches(puuid, 1);

        List<MatchModelDto> matchModel = riotApiService.getMatchModel(matchIds);
        log.info("size:{} {}",matchIds.length, matchModel.size());
        return matchModel;
    }

    @PostMapping("/score-submissions")
    public ScoreSubmissionResponse receiveScores(@Valid @RequestBody ScoreSubmission submission) {
        int count = submission.scores().size();
        log.info("Score labels received. count={}", count);
        return new ScoreSubmissionResponse(count, "점수 입력을 확인했습니다.");
    }

    @Deprecated
    @PostMapping("/submit")
    public ResponseEntity<ScoreSubmissionResponse> submitScores(@Valid @RequestBody ScoreSubmission submission) {
        return ResponseEntity.ok(receiveScores(submission));
    }

    public record ScoreSubmissionResponse(int receivedCount, String message) {}

    @GetMapping("/score/benchmark")
    public ResponseEntity<AiScoreBenchmarkResponse> benchmarkScoreInference(
            @RequestParam(defaultValue = "10") int count
    ) {
        return ResponseEntity.ok(pythonService.benchmark(count));
    }

}
