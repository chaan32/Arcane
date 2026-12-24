package com.arcane.Arcane.common.Logging;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ReadableActivityLogTest {

    @Test
    void usesCompletedRequestActivityWithSearchedRiotId() {
        String line = """
                2026-07-22 07:42:44.961 INFO  [Arcane] trace=26c08ed3c2554 thread=http-nio-8080-exec-1 com.arcane.Arcane.common.Logging.ApiLoggingInterceptor | [API][HTTP 요청 - 전적 목록 조회][SummonerController.summonerMatchesFinal][요청 성공] method=GET | uri=/api/v1/summoner/matches/1 | status=200 | elapsedMs=8258 | user=anonymous | activity=anonymous 사용자가 Hide on bush#KR1로 전적을 검색했습니다.
                """.trim();

        Optional<ReadableActivityLog.Entry> result = ReadableActivityLog.parse(line, "api");

        assertThat(result).isPresent();
        var entry = result.orElseThrow();
        assertThat(entry.category()).isEqualTo("전적/소환사");
        assertThat(entry.message()).isEqualTo("anonymous 사용자가 Hide on bush#KR1로 전적을 검색했습니다.");
    }

    @Test
    void parsesWorkerRankingCompletionAsReadableActivity() {
        String line = """
                2026-07-23 10:11:12.123 INFO  [Arcane-Worker] trace=trace-123 thread=ranking-worker logger=com.arcane.worker.ranker.service.RankingService | [WORKER][랭킹 업데이트][RankingService.updateRanking][작업 완료] jobId=ranking-1 | traceId=trace-123
                """.trim();

        Optional<ReadableActivityLog.Entry> result = ReadableActivityLog.parse(line, "worker");

        assertThat(result).isPresent();
        var entry = result.orElseThrow();
        assertThat(entry.occurredAt()).isEqualTo("2026-07-23 10:11:12.123");
        assertThat(entry.level()).isEqualTo("INFO");
        assertThat(entry.category()).isEqualTo("랭킹 업데이트");
        assertThat(entry.message()).isEqualTo("랭킹 업데이트 작업을 완료했습니다.");
        assertThat(entry.detail()).isEqualTo("작업 ID=ranking-1");
        assertThat(entry.traceId()).isEqualTo("trace-123");
        assertThat(entry.source()).isEqualTo("worker");
    }

    @Test
    void parsesWorkerRateLimitWaitAsWarningActivity() {
        String line = """
                2026-07-23 10:12:00.321 WARN  [Arcane-Worker] trace=trace-429 thread=ranking-worker logger=com.arcane.worker.ranker.service.RankingService | [WORKER][랭킹 업데이트][RankingService.requestLeagueByTier][429 대기] tier=CHALLENGER | retryAfterSeconds=125 | attempt=1/3
                """.trim();

        Optional<ReadableActivityLog.Entry> result = ReadableActivityLog.parse(line, "worker");

        assertThat(result).isPresent();
        var entry = result.orElseThrow();
        assertThat(entry.level()).isEqualTo("WARN");
        assertThat(entry.category()).isEqualTo("랭킹 업데이트");
        assertThat(entry.message()).isEqualTo("랭킹 업데이트가 Riot API 요청 제한으로 대기 중입니다.");
        assertThat(entry.detail()).isEqualTo("티어=CHALLENGER · 재시도=1/3 · 대기 시간=125초");
        assertThat(entry.traceId()).isEqualTo("trace-429");
    }

    @Test
    void ignoresNoisyPerRecordWorkerSuccessLog() {
        String line = """
                2026-07-23 10:13:00.456 INFO  [Arcane-Worker] trace=trace-match thread=dataset-worker logger=com.arcane.worker.dataset.service.MatchDatasetPersistenceService | [WORKER][매치 데이터 저장][MatchDatasetPersistenceService.saveMatch][저장 완료] matchId=KR_123 | participantCount=10
                """.trim();

        Optional<ReadableActivityLog.Entry> result = ReadableActivityLog.parse(line, "worker");

        assertThat(result).isEmpty();
    }

    @Test
    void ignoresFrequentWorkerProgressLog() {
        String line = """
                2026-07-23 10:14:00.789 INFO  [Arcane-Worker] trace=trace-progress thread=analysis-worker logger=com.arcane.worker.analysis.service.ChampionAnalysisService | [WORKER][챔피언 분석][ChampionAnalysisService.analyze][진행률 갱신] jobId=analysis-1 | progress=42% | phase=AGGREGATING
                """.trim();

        Optional<ReadableActivityLog.Entry> result = ReadableActivityLog.parse(line, "worker");

        assertThat(result).isEmpty();
    }
}
