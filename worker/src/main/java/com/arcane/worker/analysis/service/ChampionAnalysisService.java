package com.arcane.worker.analysis.service;

import com.arcane.worker.analysis.domain.ChampionAnalysisSnapshot;
import com.arcane.worker.analysis.domain.ChampionMatchUpStat;
import com.arcane.worker.analysis.domain.ChampionOptionStat;
import com.arcane.worker.analysis.domain.ChampionOptionType;
import com.arcane.worker.analysis.domain.ChampionPositionStat;
import com.arcane.worker.analysis.domain.ChampionRuneStat;
import com.arcane.worker.analysis.domain.ChampionTier;
import com.arcane.worker.common.logging.TraceIds;
import com.arcane.worker.common.logging.WorkerLogSupport;
import com.arcane.worker.analysis.repository.ChampionAnalysisSnapshotRepository;
import com.arcane.worker.analysis.repository.ChampionMatchUpStatRepository;
import com.arcane.worker.analysis.repository.ChampionOptionStatRepository;
import com.arcane.worker.analysis.repository.ChampionPositionStatRepository;
import com.arcane.worker.analysis.repository.ChampionRuneStatRepository;
import com.arcane.worker.kafka.event.dto.ChampionAnalysisRequestedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChampionAnalysisService {

    private static final String DEFAULT_SOURCE_COLLECTION = "riot_match_participant_raw";
    private static final int DEFAULT_QUEUE_ID = 420;
    private static final int WIN_RATE_SMOOTHING_GAMES = 30;
    // 이보다 적게 플레이된 챔피언은 우연의 영향이 커서 티어를 매기지 않는다 (tier = null)
    private static final int MIN_TIER_GAMES = 30;

    private static final long RECENT_WINDOW_MILLIS = TimeUnit.DAYS.toMillis(7);
    private static final int CURSOR_BATCH_SIZE = 500;
    private static final long PROGRESS_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(15);
    private static final List<String> SUMMARY_FIELDS = List.of("championId", "teamPosition", "gameEndTimestamp");
    private static final List<String> ANALYSIS_FIELDS = List.of(
            "matchId", "gameVersion", "teamId", "win", "kills", "deaths", "assists", "kda",
            "totalMinionKills", "totalDamageDealtToChampions", "totalDamageTaken", "visionScore",
            "item0", "item1", "item2", "item3", "item4", "item5", "summoner1Id", "summoner2Id",
            "perks.statPerks", "perks.styles.style", "perks.styles.selections.perk"
    );
    private static final Set<String> VALID_POSITIONS = Set.of("TOP", "JUNGLE", "MIDDLE", "BOTTOM", "UTILITY");

    private final MongoTemplate mongoTemplate;
    private final ChampionAnalysisSnapshotRepository championAnalysisSnapshotRepository;
    private final ChampionPositionStatRepository championPositionStatRepository;
    private final ChampionOptionStatRepository championOptionStatRepository;
    private final ChampionMatchUpStatRepository championMatchUpStatRepository;
    private final ChampionRuneStatRepository championRuneStatRepository;

    @Transactional
    public AnalysisResult analyze(
            ChampionAnalysisRequestedEvent event,
            Consumer<AnalysisProgress> progressSink
    ) {
        String snapshotId = "champion-analysis-" + UUID.randomUUID();
        int queueId = event.queueId() == null ? DEFAULT_QUEUE_ID : event.queueId();
        String sourceCollection = resolveSourceCollection(event.sourceCollection());

        ChampionAnalysisSnapshot snapshot = ChampionAnalysisSnapshot.running(
                snapshotId,
                queueId,
                sourceCollection,
                event.requestedBy()
        );

        championAnalysisSnapshotRepository.saveAndFlush(snapshot);
        reportProgress(
                event,
                progressSink,
                snapshotId,
                5,
                "SNAPSHOT_CREATED",
                "분석 스냅샷 생성 완료",
                0,
                0,
                0,
                "UNKNOWN"
        );

        try {
            AnalysisTotals totals = new AnalysisTotals();
            Runnable readingProgress = () -> reportProgress(
                    event, progressSink, snapshotId, 10, "SCANNING", "분석 기간 계산 중",
                    0, 0, 0, "UNKNOWN");
            long recentCutoff = findRecentCutoff(queueId, sourceCollection, readingProgress);
            Runnable countingProgress = () -> reportProgress(
                    event, progressSink, snapshotId, 20, "AGGREGATING", "경기별 통계 집계 중",
                    totals.participants, totals.matches, totals.championIds.size(), "UNKNOWN");
            countingProgress.run();
            collectTotals(queueId, sourceCollection, recentCutoff, totals, countingProgress);

            int totalParticipants = totals.participants;
            int totalMatches = totals.matches;
            int totalChampions = totals.championIds.size();
            if (totalParticipants == 0) {
                throw new NoAnalysisDataException();
            }
            String patchVersion = totals.patchVersion();
            snapshot.updatePatchVersion(patchVersion);

            List<ChampionPositionStat> positionStats = buildPositionStats(
                    totals.positions, totals.gamesByPosition, snapshotId, queueId);
            List<ChampionOptionStat> optionStats = buildOptionStats(
                    totals.options, totals.gamesByChampionPosition, snapshotId, queueId);
            List<ChampionMatchUpStat> matchUpStats = buildMatchUpStats(totals.matchUps, snapshotId, queueId);
            List<ChampionRuneStat> runeStats = buildRuneStats(
                    totals.runes, totals.gamesByChampionPosition, snapshotId, queueId);

            reportProgress(
                    event,
                    progressSink,
                    snapshotId,
                    94,
                    "PERSISTING",
                    "분석 결과 MySQL 저장 시작",
                    totalParticipants,
                    totalMatches,
                    totalChampions,
                    patchVersion
            );

            championPositionStatRepository.saveAll(positionStats);
            championOptionStatRepository.saveAll(optionStats);
            championMatchUpStatRepository.saveAll(matchUpStats);
            championRuneStatRepository.saveAll(runeStats);

            snapshot.setComplete(totalParticipants, totalMatches, totalChampions);

            championAnalysisSnapshotRepository.findByActiveTrue()
                    .filter(activeSnapshot -> !activeSnapshot.getId().equals(snapshot.getId()))
                    .ifPresent(ChampionAnalysisSnapshot::deactivate);

            snapshot.activate();
            championAnalysisSnapshotRepository.save(snapshot);
            log.info(logMessage(
                    "ChampionAnalysisService.analyze",
                    "완료",
                    "jobId=" + event.jobId()
                            + " | traceId=" + TraceIds.normalize(event.traceId())
                            + " | snapshotId=" + snapshotId
                            + " | queueId=" + queueId
                            + " | patchVersion=" + patchVersion
                            + " | participants=" + totalParticipants
                            + " | matches=" + totalMatches
                            + " | champions=" + totalChampions
                            + " | positionStats=" + positionStats.size()
                            + " | optionStats=" + optionStats.size()
                            + " | matchUpStats=" + matchUpStats.size()
                            + " | runeStats=" + runeStats.size()
            ));

            return new AnalysisResult(
                    snapshotId,
                    totalParticipants,
                    totalMatches,
                    totalChampions,
                    patchVersion
            );

        } catch (RuntimeException exception) {
            log.error(logMessage(
                            "ChampionAnalysisService.analyze",
                            "실패",
                            "jobId=" + event.jobId()
                                    + " | traceId=" + TraceIds.normalize(event.traceId())
                                    + " | snapshotId=" + snapshotId
                                    + " | reason=" + exception.getMessage()
                    ),
                    exception
            );

            throw exception;
        }
    }

    private String resolveSourceCollection(String sourceCollection) {
        if (sourceCollection == null || sourceCollection.isBlank()) {
            return DEFAULT_SOURCE_COLLECTION;
        }
        return sourceCollection;
    }

    private void reportProgress(
            ChampionAnalysisRequestedEvent event,
            Consumer<AnalysisProgress> progressSink,
            String snapshotId,
            int progressPercent,
            String phase,
            String message,
            int totalParticipants,
            int totalMatches,
            int totalChampions,
            String patchVersion
    ) {
        AnalysisProgress progress = new AnalysisProgress(
                snapshotId,
                progressPercent,
                phase,
                message,
                totalParticipants,
                totalMatches,
                totalChampions,
                patchVersion
        );

        log.info(logMessage(
                "ChampionAnalysisService.analyze",
                "진행률 갱신",
                "jobId=" + event.jobId()
                        + " | progress=" + progressPercent + "%"
                        + " | phase=" + phase
                        + " | message=" + message
        ));

        if (progressSink == null) {
            return;
        }

        try {
            progressSink.accept(progress);
        } catch (Exception exception) {
            log.warn(logMessage(
                    "ChampionAnalysisService.reportProgress",
                    "진행률 발행 실패",
                    "jobId=" + event.jobId()
                            + " | progress=" + progressPercent + "%"
                            + " | reason=" + exception.getMessage()
            ));
        }
    }

    private String logMessage(String method, String status, String detail) {
        return WorkerLogSupport.log("챔피언 분석", method, status, detail);
    }

    private Query participantQuery(int queueId, List<String> extraFields) {
        Query query = new Query(Criteria.where("queueId").is(queueId)).cursorBatchSize(CURSOR_BATCH_SIZE);
        query.fields().exclude("_id");
        for (String field : SUMMARY_FIELDS) {
            includeParticipantField(query, field);
        }
        for (String field : extraFields) {
            includeParticipantField(query, field);
        }
        return query;
    }

    private void includeParticipantField(Query query, String field) {
        query.fields().include(field);
        query.fields().include("participantPayload." + field);
    }

    private long findRecentCutoff(int queueId, String sourceCollection, Runnable progress) {
        long latestTimestamp = 0;
        long lastReport = System.nanoTime();
        try (var stream = mongoTemplate.stream(participantQuery(queueId, List.of()), Document.class, sourceCollection)) {
            var cursor = stream.iterator();
            while (cursor.hasNext()) {
                Document participant = cursor.next();
                if (isValidParticipant(participant)) {
                    latestTimestamp = Math.max(latestTimestamp, longValue(participant, "gameEndTimestamp"));
                }
                if (System.nanoTime() - lastReport >= PROGRESS_INTERVAL_NANOS) {
                    progress.run();
                    lastReport = System.nanoTime();
                }
            }
        }
        return Math.max(0L, latestTimestamp - RECENT_WINDOW_MILLIS);
    }

    private void collectTotals(int queueId, String sourceCollection, long recentCutoff,
                               AnalysisTotals totals, Runnable progress) {
        Query query = participantQuery(queueId, ANALYSIS_FIELDS)
                .with(Sort.by("matchId"))
                .allowDiskUse(true);
        List<Document> matchParticipants = new ArrayList<>(10);
        String currentMatch = null;
        long lastReport = System.nanoTime();

        try (var stream = mongoTemplate.stream(query, Document.class, sourceCollection)) {
            var cursor = stream.iterator();
            while (cursor.hasNext()) {
                Document participant = cursor.next();
                if (isValidParticipant(participant)) {
                    totals.accept(participant, recentCutoff);
                    String matchId = participant.getString("matchId");
                    if (matchId != null && !matchId.isBlank()) {
                        if (!matchId.equals(currentMatch)) {
                            accumulateMatchUpStats(matchParticipants, totals.matchUps);
                            matchParticipants.clear();
                            currentMatch = matchId;
                            totals.matches++;
                        }
                        matchParticipants.add(participant);
                    }
                }
                if (System.nanoTime() - lastReport >= PROGRESS_INTERVAL_NANOS) {
                    progress.run();
                    lastReport = System.nanoTime();
                }
            }
        }
        accumulateMatchUpStats(matchParticipants, totals.matchUps);
    }

    private class AnalysisTotals {
        private final Map<String, Integer> gamesByPosition = new HashMap<>();
        private final Map<ChampionPositionKey, Integer> gamesByChampionPosition = new HashMap<>();
        private final Map<ChampionPositionKey, ChampionAggregate> positions = new HashMap<>();
        private final Map<OptionKey, OptionAggregate> options = new HashMap<>();
        private final Map<MatchUpKey, MatchUpAggregate> matchUps = new HashMap<>();
        private final Map<RuneKey, RuneAggregate> runes = new HashMap<>();
        private final Map<String, Integer> versionCounts = new HashMap<>();
        private final Set<Long> championIds = new HashSet<>();
        private int participants;
        private int matches;

        private void accept(Document participant, long recentCutoff) {
            Long championId = longObject(participant, "championId");
            String position = stringValue(participant, "teamPosition");
            ChampionPositionKey key = new ChampionPositionKey(championId, position);

            participants++;
            championIds.add(championId);
            gamesByPosition.merge(position, 1, Integer::sum);
            gamesByChampionPosition.merge(key, 1, Integer::sum);
            positions.computeIfAbsent(key, ignored -> new ChampionAggregate(championId, position))
                    .accept(participant, recentCutoff);
            accumulateOptionStats(participant, championId, position, options);
            accumulateRuneStats(participant, championId, position, runes);

            String version = stringValue(participant, "gameVersion");
            if (version != null && !version.isBlank()) {
                versionCounts.merge(version, 1, Integer::sum);
            }
        }

        private String patchVersion() {
            return versionCounts.entrySet().stream()
                    .max(Map.Entry.comparingByValue())
                    .map(Map.Entry::getKey)
                    .orElse("UNKNOWN");
        }
    }

    private List<ChampionPositionStat> buildPositionStats(
            Map<ChampionPositionKey, ChampionAggregate> aggregateMap,
            Map<String, Integer> totalGamesByPosition,
            String snapshotId, int queueId
    ) {
        List<ChampionTierCandidate> candidates = aggregateMap.values().stream()
                .map(aggregate -> aggregate.toCandidate(totalGamesByPosition.getOrDefault(aggregate.position, 0)))
                .toList();

        // 한두 판의 극단적인 KDA가 기준값이 되지 않도록 티어 대상만으로 최댓값과 순위를 구한다
        List<ChampionTierCandidate> ranked = candidates.stream()
                .filter(candidate -> candidate.games >= MIN_TIER_GAMES)
                .toList();
        Map<String, PositionMaxValues> maxValuesByPosition = findMaxValuesByPosition(ranked);

        for (ChampionTierCandidate candidate : candidates) {
            PositionMaxValues maxValues = maxValuesByPosition.getOrDefault(
                    candidate.position, new PositionMaxValues());
            candidate.calculateRfmScore(maxValues);
        }

        assignTierByPosition(ranked);

        LocalDateTime now = LocalDateTime.now();
        return candidates.stream()
                .map(candidate -> candidate.toEntity(snapshotId, queueId, now))
                .toList();
    }

    private void accumulateOptionStats(Document participant, Long championId, String position,
                                       Map<OptionKey, OptionAggregate> aggregateMap) {
        boolean win = booleanValue(participant, "win");
        Set<Long> itemIds = new HashSet<>();
        for (int index = 0; index <= 5; index++) {
            Long itemId = longObject(participant, "item" + index);
            if (itemId != null && itemId > 0) {
                itemIds.add(itemId);
            }
        }

        for (Long itemId : itemIds) {
            OptionKey key = new OptionKey(
                    championId,
                    position,
                    ChampionOptionType.ITEM,
                    "item:" + itemId
            );
            aggregateMap.computeIfAbsent(
                            key,
                            ignored -> new OptionAggregate(
                                    championId,
                                    position,
                                    ChampionOptionType.ITEM,
                                    "item:" + itemId,
                                    itemId,
                                    null,
                                    null
                            )
                    )
                    .accept(win);
        }

        int spell1Id = intValue(participant, "summoner1Id");
        int spell2Id = intValue(participant, "summoner2Id");
        if (spell1Id > 0 && spell2Id > 0) {
            int firstSpellId = Math.min(spell1Id, spell2Id);
            int secondSpellId = Math.max(spell1Id, spell2Id);
            OptionKey key = new OptionKey(
                    championId,
                    position,
                    ChampionOptionType.SPELL,
                    "spell:" + firstSpellId + ":" + secondSpellId
            );
            aggregateMap.computeIfAbsent(
                            key,
                            ignored -> new OptionAggregate(
                                    championId,
                                    position,
                                    ChampionOptionType.SPELL,
                                    "spell:" + firstSpellId + ":" + secondSpellId,
                                    null,
                                    firstSpellId,
                                    secondSpellId
                            )
                    )
                    .accept(win);
        }
    }

    private List<ChampionOptionStat> buildOptionStats(
            Map<OptionKey, OptionAggregate> aggregateMap,
            Map<ChampionPositionKey, Integer> totalGamesByChampionPosition,
            String snapshotId, int queueId
    ) {
        LocalDateTime now = LocalDateTime.now();
        return aggregateMap.values().stream()
                .map(aggregate -> aggregate.toOptionEntity(
                        snapshotId,
                        queueId,
                        totalGamesByChampionPosition.getOrDefault(
                                new ChampionPositionKey(aggregate.championId, aggregate.position),
                                0
                        ),
                        now
                ))
                .toList();
    }

    private void accumulateMatchUpStats(List<Document> matchParticipants,
                                        Map<MatchUpKey, MatchUpAggregate> aggregateMap) {
        for (Document participant : matchParticipants) {
            Long championId = longObject(participant, "championId");
            String position = stringValue(participant, "teamPosition");
            Integer teamId = integerObject(participant, "teamId");
            if (championId == null || position == null || teamId == null) {
                continue;
            }

            for (Document opponent : matchParticipants) {
                Long opponentChampionId = longObject(opponent, "championId");
                String opponentPosition = stringValue(opponent, "teamPosition");
                Integer opponentTeamId = integerObject(opponent, "teamId");
                if (opponentChampionId == null
                        || opponentPosition == null
                        || opponentTeamId == null
                        || !position.equals(opponentPosition)
                        || teamId.equals(opponentTeamId)) {
                    continue;
                }

                MatchUpKey key = new MatchUpKey(championId, opponentChampionId, position);
                aggregateMap.computeIfAbsent(
                                key,
                                ignored -> new MatchUpAggregate(championId, opponentChampionId, position)
                        )
                        .accept(participant);
            }
        }
    }

    private List<ChampionMatchUpStat> buildMatchUpStats(
            Map<MatchUpKey, MatchUpAggregate> aggregateMap, String snapshotId, int queueId
    ) {
        LocalDateTime now = LocalDateTime.now();
        return aggregateMap.values().stream()
                .map(aggregate -> aggregate.toEntity(snapshotId, queueId, now))
                .toList();
    }

    private void accumulateRuneStats(Document participant, Long championId, String position,
                                     Map<RuneKey, RuneAggregate> aggregateMap) {
        RuneBuild runeBuild = extractRuneBuild(participant);
        if (runeBuild == null) {
            return;
        }
        RuneKey key = new RuneKey(championId, position, runeBuild.runeKey());
        aggregateMap.computeIfAbsent(key, ignored -> new RuneAggregate(championId, position, runeBuild))
                .accept(booleanValue(participant, "win"));
    }

    private List<ChampionRuneStat> buildRuneStats(
            Map<RuneKey, RuneAggregate> aggregateMap,
            Map<ChampionPositionKey, Integer> totalGamesByChampionPosition,
            String snapshotId, int queueId
    ) {
        LocalDateTime now = LocalDateTime.now();
        return aggregateMap.values().stream()
                .map(aggregate -> aggregate.toEntity(
                        snapshotId,
                        queueId,
                        totalGamesByChampionPosition.getOrDefault(
                                new ChampionPositionKey(aggregate.championId, aggregate.position),
                                0
                        ),
                        now
                ))
                .toList();
    }

    private Map<String, PositionMaxValues> findMaxValuesByPosition(List<ChampionTierCandidate> candidates) {
        Map<String, PositionMaxValues> result = new HashMap<>();
        for (ChampionTierCandidate candidate : candidates) {
            result.computeIfAbsent(candidate.position, ignored -> new PositionMaxValues())
                    .accept(candidate);
        }
        return result;
    }

    private void assignTierByPosition(List<ChampionTierCandidate> candidates) {
        Map<String, List<ChampionTierCandidate>> candidatesByPosition = new HashMap<>();
        for (ChampionTierCandidate candidate : candidates) {
            candidatesByPosition.computeIfAbsent(candidate.position, ignored -> new ArrayList<>())
                    .add(candidate);
        }

        for (List<ChampionTierCandidate> positionCandidates : candidatesByPosition.values()) {
            positionCandidates.sort(Comparator.comparingDouble(ChampionTierCandidate::tierScore).reversed());
            int size = positionCandidates.size();
            for (int index = 0; index < size; index++) {
                double rankPercent = (index + 1) / (double) size;
                positionCandidates.get(index).tier = tierByRank(index, rankPercent);
            }
        }
    }

    private ChampionTier tierByRank(int index, double rankPercent) {
        if (index == 0 || rankPercent <= 0.03) {
            return ChampionTier.OP;
        }
        if (rankPercent <= 0.15) {
            return ChampionTier.TIER_1;
        }
        if (rankPercent <= 0.35) {
            return ChampionTier.TIER_2;
        }
        if (rankPercent <= 0.65) {
            return ChampionTier.TIER_3;
        }
        return ChampionTier.TIER_4;
    }

    private boolean isValidParticipant(Document participant) {
        Long championId = longObject(participant, "championId");
        String position = stringValue(participant, "teamPosition");
        return championId != null
                && championId > 0
                && position != null
                && VALID_POSITIONS.contains(position);
    }

    private BigDecimal decimal(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private double percent(int numerator, int denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return numerator * 100.0 / denominator;
    }

    private double normalized(double value, double maxValue) {
        if (maxValue <= 0.0) {
            return 0.0;
        }
        return Math.min(100.0, value * 100.0 / maxValue);
    }

    private Object rawValue(Document document, String key) {
        Object value = document.get(key);
        if (value != null) {
            return value;
        }

        Object payload = document.get("participantPayload");
        return mapValue(payload, key);
    }

    private Object mapValue(Object source, String key) {
        if (source instanceof Document document) {
            return document.get(key);
        }
        if (source instanceof Map<?, ?> map) {
            return map.get(key);
        }
        return null;
    }

    private String stringValue(Document document, String key) {
        Object value = rawValue(document, key);
        if (value == null) {
            return null;
        }
        return value.toString();
    }

    private int intValue(Document document, String key) {
        return integerFrom(rawValue(document, key));
    }

    private Integer integerObject(Document document, String key) {
        Object value = rawValue(document, key);
        if (value == null) {
            return null;
        }
        return integerFrom(value);
    }

    private int integerFrom(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(value.toString());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private long longValue(Document document, String key) {
        Long value = longObject(document, key);
        return value == null ? 0L : value;
    }

    private Long longObject(Document document, String key) {
        return longFrom(rawValue(document, key));
    }

    private Long longFrom(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private double doubleValue(Document document, String key) {
        return doubleFrom(rawValue(document, key));
    }

    private double doubleFrom(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value == null) {
            return 0.0;
        }
        try {
            return Double.parseDouble(value.toString());
        } catch (NumberFormatException ignored) {
            return 0.0;
        }
    }

    private boolean booleanValue(Document document, String key) {
        return booleanFrom(rawValue(document, key));
    }

    private boolean booleanFrom(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        return value != null && Boolean.parseBoolean(value.toString());
    }

    private RuneBuild extractRuneBuild(Document participant) {
        Object perks = rawValue(participant, "perks");
        Object statPerks = mapValue(perks, "statPerks");
        Object styles = mapValue(perks, "styles");

        if (!(styles instanceof List<?> styleList) || styleList.size() < 2) {
            return null;
        }

        Object primaryStyle = styleList.get(0);
        Object subStyle = styleList.get(1);

        int primaryStyleId = integerFrom(mapValue(primaryStyle, "style"));
        int subStyleId = integerFrom(mapValue(subStyle, "style"));
        List<Integer> primaryPerks = selectedPerks(primaryStyle, 4);
        List<Integer> subPerks = selectedPerks(subStyle, 2);

        if (primaryStyleId <= 0 || subStyleId <= 0 || primaryPerks.isEmpty()) {
            return null;
        }

        int primaryPerk1 = perkAt(primaryPerks, 0);
        int primaryPerk2 = perkAt(primaryPerks, 1);
        int primaryPerk3 = perkAt(primaryPerks, 2);
        int primaryPerk4 = perkAt(primaryPerks, 3);
        int subPerk1 = perkAt(subPerks, 0);
        int subPerk2 = perkAt(subPerks, 1);
        int offense = integerFrom(mapValue(statPerks, "offense"));
        int flex = integerFrom(mapValue(statPerks, "flex"));
        int defense = integerFrom(mapValue(statPerks, "defense"));

        String runeKey = primaryStyleId + ":"
                + subStyleId + ":"
                + primaryPerk1 + ":"
                + primaryPerk2 + ":"
                + primaryPerk3 + ":"
                + primaryPerk4 + ":"
                + subPerk1 + ":"
                + subPerk2 + ":"
                + offense + ":"
                + flex + ":"
                + defense;

        return new RuneBuild(
                runeKey,
                primaryStyleId,
                subStyleId,
                primaryPerk1,
                primaryPerk2,
                primaryPerk3,
                primaryPerk4,
                subPerk1,
                subPerk2,
                offense,
                flex,
                defense
        );
    }

    private List<Integer> selectedPerks(Object style, int limit) {
        Object selections = mapValue(style, "selections");
        if (!(selections instanceof List<?> selectionList)) {
            return List.of();
        }

        return selectionList.stream()
                .map(selection -> integerFrom(mapValue(selection, "perk")))
                .filter(perk -> perk > 0)
                .limit(limit)
                .toList();
    }

    private int perkAt(List<Integer> perks, int index) {
        if (index >= perks.size()) {
            return 0;
        }
        return perks.get(index);
    }

    public static class NoAnalysisDataException extends IllegalStateException {
        private NoAnalysisDataException() {
            super("분석할 참가자 데이터가 없습니다.");
        }
    }

    public record AnalysisResult(
            String snapshotId,
            Integer totalParticipants,
            Integer totalMatches,
            Integer totalChampions,
            String patchVersion
    ) {
    }

    public record AnalysisProgress(
            String snapshotId,
            Integer progressPercent,
            String phase,
            String message,
            Integer totalParticipants,
            Integer totalMatches,
            Integer totalChampions,
            String patchVersion
    ) {
    }

    private record ChampionPositionKey(Long championId, String position) {
    }

    private record OptionKey(
            Long championId,
            String position,
            ChampionOptionType optionType,
            String optionKey
    ) {
    }

    private record MatchUpKey(Long championId, Long opponentChampionId, String position) {
    }

    private record RuneKey(Long championId, String position, String runeKey) {
    }

    private record RuneBuild(
            String runeKey,
            Integer primaryStyle,
            Integer subStyle,
            Integer primaryPerk1,
            Integer primaryPerk2,
            Integer primaryPerk3,
            Integer primaryPerk4,
            Integer subPerk1,
            Integer subPerk2,
            Integer offense,
            Integer flex,
            Integer defense
    ) {
    }

    private class OptionAggregate {
        private final Long championId;
        private final String position;
        private final ChampionOptionType optionType;
        private final String optionKey;
        private final Long itemId;
        private final Integer spell1Id;
        private final Integer spell2Id;
        private int games;
        private int wins;

        private OptionAggregate(
                Long championId,
                String position,
                ChampionOptionType optionType,
                String optionKey,
                Long itemId,
                Integer spell1Id,
                Integer spell2Id
        ) {
            this.championId = championId;
            this.position = position;
            this.optionType = optionType;
            this.optionKey = optionKey;
            this.itemId = itemId;
            this.spell1Id = spell1Id;
            this.spell2Id = spell2Id;
        }

        private void accept(boolean win) {
            games++;
            if (win) {
                wins++;
            }
        }

        private ChampionOptionStat toOptionEntity(
                String snapshotId,
                int queueId,
                int totalChampionPositionGames,
                LocalDateTime now
        ) {
            int losses = games - wins;
            return ChampionOptionStat.builder()
                    .snapshotId(snapshotId)
                    .championId(championId)
                    .queueId(queueId)
                    .teamPosition(position)
                    .optionType(optionType)
                    .optionKey(optionKey)
                    .itemId(itemId)
                    .spell1Id(spell1Id)
                    .spell2Id(spell2Id)
                    .games(games)
                    .wins(wins)
                    .losses(losses)
                    .winRate(decimal(percent(wins, games)))
                    .pickRate(decimal(percent(games, totalChampionPositionGames)))
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
        }
    }

    private class MatchUpAggregate {
        private final Long championId;
        private final Long opponentChampionId;
        private final String position;
        private int games;
        private int wins;
        private double kda;
        private double damageDealt;
        private double cs;

        private MatchUpAggregate(Long championId, Long opponentChampionId, String position) {
            this.championId = championId;
            this.opponentChampionId = opponentChampionId;
            this.position = position;
        }

        private void accept(Document participant) {
            games++;
            if (booleanValue(participant, "win")) {
                wins++;
            }
            kda += doubleValue(participant, "kda");
            damageDealt += longValue(participant, "totalDamageDealtToChampions");
            cs += intValue(participant, "totalMinionKills");
        }

        private ChampionMatchUpStat toEntity(String snapshotId, int queueId, LocalDateTime now) {
            int losses = games - wins;
            return ChampionMatchUpStat.builder()
                    .snapshotId(snapshotId)
                    .championId(championId)
                    .opponentChampionId(opponentChampionId)
                    .queueId(queueId)
                    .teamPosition(position)
                    .games(games)
                    .wins(wins)
                    .losses(losses)
                    .winRate(decimal(percent(wins, games)))
                    .avgKda(decimal(kda / games))
                    .avgDamageDealt(decimal(damageDealt / games))
                    .avgCs(decimal(cs / games))
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
        }
    }

    private class RuneAggregate {
        private final Long championId;
        private final String position;
        private final RuneBuild runeBuild;
        private int games;
        private int wins;

        private RuneAggregate(Long championId, String position, RuneBuild runeBuild) {
            this.championId = championId;
            this.position = position;
            this.runeBuild = runeBuild;
        }

        private void accept(boolean win) {
            games++;
            if (win) {
                wins++;
            }
        }

        private ChampionRuneStat toEntity(
                String snapshotId,
                int queueId,
                int totalChampionPositionGames,
                LocalDateTime now
        ) {
            int losses = games - wins;
            return ChampionRuneStat.builder()
                    .snapshotId(snapshotId)
                    .championId(championId)
                    .queueId(queueId)
                    .teamPosition(position)
                    .runeKey(runeBuild.runeKey())
                    .primaryStyle(runeBuild.primaryStyle())
                    .subStyle(runeBuild.subStyle())
                    .primaryPerk1(runeBuild.primaryPerk1())
                    .primaryPerk2(runeBuild.primaryPerk2())
                    .primaryPerk3(runeBuild.primaryPerk3())
                    .primaryPerk4(runeBuild.primaryPerk4())
                    .subPerk1(runeBuild.subPerk1())
                    .subPerk2(runeBuild.subPerk2())
                    .offense(runeBuild.offense())
                    .flex(runeBuild.flex())
                    .defense(runeBuild.defense())
                    .games(games)
                    .wins(wins)
                    .losses(losses)
                    .winRate(decimal(percent(wins, games)))
                    .pickRate(decimal(percent(games, totalChampionPositionGames)))
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
        }
    }

    private class ChampionAggregate {
        private final Long championId;
        private final String position;
        private int games;
        private int wins;
        private int recentGames;
        private double kills;
        private double deaths;
        private double assists;
        private double kda;
        private double cs;
        private double damageDealt;
        private double damageTaken;
        private double visionScore;

        private ChampionAggregate(Long championId, String position) {
            this.championId = championId;
            this.position = position;
        }

        private void accept(Document participant, long recentCutoff) {
            games++;
            if (booleanValue(participant, "win")) {
                wins++;
            }
            if (longValue(participant, "gameEndTimestamp") >= recentCutoff) {
                recentGames++;
            }
            kills += intValue(participant, "kills");
            deaths += intValue(participant, "deaths");
            assists += intValue(participant, "assists");
            kda += doubleValue(participant, "kda");
            cs += intValue(participant, "totalMinionKills");
            damageDealt += longValue(participant, "totalDamageDealtToChampions");
            damageTaken += longValue(participant, "totalDamageTaken");
            visionScore += intValue(participant, "visionScore");
        }

        private ChampionTierCandidate toCandidate(int totalPositionGames) {
            int losses = games - wins;
            double winRate = percent(wins, games);
            double adjustedWinRate = (wins + 0.5 * WIN_RATE_SMOOTHING_GAMES)
                    * 100.0
                    / (games + WIN_RATE_SMOOTHING_GAMES);
            double pickRate = percent(games, totalPositionGames);
            double recencyScore = percent(recentGames, games);

            return new ChampionTierCandidate(
                    championId,
                    position,
                    games,
                    wins,
                    losses,
                    winRate,
                    adjustedWinRate,
                    pickRate,
                    recencyScore,
                    kills / games,
                    deaths / games,
                    assists / games,
                    kda / games,
                    cs / games,
                    damageDealt / games,
                    damageTaken / games,
                    visionScore / games
            );
        }
    }

    private class PositionMaxValues {
        private double pickRate;
        private double avgKda;
        private double avgCs;
        private double avgDamageDealt;
        private double avgVisionScore;

        private void accept(ChampionTierCandidate candidate) {
            pickRate = Math.max(pickRate, candidate.pickRate);
            avgKda = Math.max(avgKda, candidate.avgKda);
            avgCs = Math.max(avgCs, candidate.avgCs);
            avgDamageDealt = Math.max(avgDamageDealt, candidate.avgDamageDealt);
            avgVisionScore = Math.max(avgVisionScore, candidate.avgVisionScore);
        }
    }

    private class ChampionTierCandidate {
        private final Long championId;
        private final String position;
        private final int games;
        private final int wins;
        private final int losses;
        private final double winRate;
        private final double adjustedWinRate;
        private final double pickRate;
        private final double recencyScore;
        private final double avgKills;
        private final double avgDeaths;
        private final double avgAssists;
        private final double avgKda;
        private final double avgCs;
        private final double avgDamageDealt;
        private final double avgDamageTaken;
        private final double avgVisionScore;
        private double frequencyScore;
        private double performanceScore;
        private double tierScore;
        private ChampionTier tier;

        private ChampionTierCandidate(
                Long championId,
                String position,
                int games,
                int wins,
                int losses,
                double winRate,
                double adjustedWinRate,
                double pickRate,
                double recencyScore,
                double avgKills,
                double avgDeaths,
                double avgAssists,
                double avgKda,
                double avgCs,
                double avgDamageDealt,
                double avgDamageTaken,
                double avgVisionScore
        ) {
            this.championId = championId;
            this.position = position;
            this.games = games;
            this.wins = wins;
            this.losses = losses;
            this.winRate = winRate;
            this.adjustedWinRate = adjustedWinRate;
            this.pickRate = pickRate;
            this.recencyScore = recencyScore;
            this.avgKills = avgKills;
            this.avgDeaths = avgDeaths;
            this.avgAssists = avgAssists;
            this.avgKda = avgKda;
            this.avgCs = avgCs;
            this.avgDamageDealt = avgDamageDealt;
            this.avgDamageTaken = avgDamageTaken;
            this.avgVisionScore = avgVisionScore;
        }

        private void calculateRfmScore(PositionMaxValues maxValues) {
            frequencyScore = normalized(pickRate, maxValues.pickRate);

            double kdaScore = normalized(avgKda, maxValues.avgKda);
            double damageScore = normalized(avgDamageDealt, maxValues.avgDamageDealt);
            double csScore = normalized(avgCs, maxValues.avgCs);
            double visionScore = normalized(avgVisionScore, maxValues.avgVisionScore);
            double utilityScore = (csScore + visionScore) / 2.0;
            performanceScore = adjustedWinRate * 0.55
                    + kdaScore * 0.20
                    + damageScore * 0.15
                    + utilityScore * 0.10;

            double rawTierScore = recencyScore * 0.20
                    + frequencyScore * 0.25
                    + performanceScore * 0.55;

            double sampleConfidence = Math.min(1.0, games / (double) WIN_RATE_SMOOTHING_GAMES);
            tierScore = rawTierScore * (0.75 + sampleConfidence * 0.25);
        }

        private double tierScore() {
            return tierScore;
        }

        private ChampionPositionStat toEntity(String snapshotId, int queueId, LocalDateTime now) {
            return ChampionPositionStat.builder()
                    .snapshotId(snapshotId)
                    .championId(championId)
                    .queueId(queueId)
                    .teamPosition(position)
                    .games(games)
                    .wins(wins)
                    .losses(losses)
                    .winRate(decimal(winRate))
                    .pickRate(decimal(pickRate))
                    .adjustedWinRate(decimal(adjustedWinRate))
                    .recencyScore(decimal(recencyScore))
                    .frequencyScore(decimal(frequencyScore))
                    .performanceScore(decimal(performanceScore))
                    .tierScore(decimal(tierScore))
                    .tier(tier)
                    .avgKills(decimal(avgKills))
                    .avgDeaths(decimal(avgDeaths))
                    .avgAssists(decimal(avgAssists))
                    .avgKda(decimal(avgKda))
                    .avgCs(decimal(avgCs))
                    .avgDamageDealt(decimal(avgDamageDealt))
                    .avgDamageTaken(decimal(avgDamageTaken))
                    .avgVisionScore(decimal(avgVisionScore))
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
        }
    }
}
