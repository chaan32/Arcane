package com.arcane.Arcane.riot.analysis.service;

import com.arcane.Arcane.common.Exception.Normal.CannotFoundChampion;
import com.arcane.Arcane.riot.Data.Champion.Champion;
import com.arcane.Arcane.riot.Data.Champion.repository.ChampionRepository;
import com.arcane.Arcane.riot.analysis.domain.ChampionAnalysisSnapshot;
import com.arcane.Arcane.riot.analysis.domain.ChampionMatchUpStat;
import com.arcane.Arcane.riot.analysis.domain.ChampionOptionStat;
import com.arcane.Arcane.riot.analysis.domain.ChampionOptionType;
import com.arcane.Arcane.riot.analysis.domain.ChampionPositionStat;
import com.arcane.Arcane.riot.analysis.domain.ChampionRuneStat;
import com.arcane.Arcane.riot.analysis.domain.ChampionTier;
import com.arcane.Arcane.riot.analysis.repository.ChampionAnalysisSnapshotRepository;
import com.arcane.Arcane.riot.analysis.repository.ChampionMatchUpStatRepository;
import com.arcane.Arcane.riot.analysis.repository.ChampionOptionStatRepository;
import com.arcane.Arcane.riot.analysis.repository.ChampionPositionStatRepository;
import com.arcane.Arcane.riot.analysis.repository.ChampionRuneStatRepository;
import com.arcane.Arcane.web.Statistics.dto.ChampionNameResDto;
import com.arcane.Arcane.web.Statistics.dto.CounterChampionResDto;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.arcane.Arcane.riot.analysis.dto.AnalysisResponses.*;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class AnalysisQueryService {
    // 분석 스냅샷은 몇 시간에 한 번 바뀌므로 결과를 잠깐 캐시한다. 새 스냅샷이 활성화돼도 최대 이 시간 안에 반영된다.
    private final com.arcane.Arcane.common.Cache.TtlCache<String, Object> resultCache =
            new com.arcane.Arcane.common.Cache.TtlCache<>(java.time.Duration.ofSeconds(60), 1000);

    @SuppressWarnings("unchecked")
    private <T> T cached(String key, java.util.function.Supplier<T> loader) {
        return (T) resultCache.get(key, loader::get);
    }

    private final ChampionAnalysisSnapshotRepository championAnalysisSnapshotRepository;
    private final ChampionPositionStatRepository championPositionStatRepository;
    private final ChampionOptionStatRepository championOptionStatRepository;
    private final ChampionMatchUpStatRepository championMatchUpStatRepository;
    private final ChampionRuneStatRepository championRuneStatRepository;
    private final ChampionRepository championRepository;

    public List<AnalysisTierResponse> getPositionTier(String position) {
        return cached("tier:" + position, () -> computeGetPositionTier(position));
    }

    private List<AnalysisTierResponse> computeGetPositionTier(String position) {
        String teamPosition = toTeamPosition(position);
        Map<Long, Champion> championMap = findChampionMap();
        String snapshotId = findActiveSnapshotId().orElse(null);
        if (snapshotId == null) {
            return List.of();
        }

        List<ChampionPositionStat> stats = championPositionStatRepository.findBySnapshotId(snapshotId)
                .stream()
                .filter(stat -> stat.getTeamPosition().equals(teamPosition))
                .sorted(Comparator.comparing((ChampionPositionStat stat) -> stat.getTier() == null)
                        .thenComparing(
                        ChampionPositionStat::getTierScore,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ))
                .toList();

        // 챔피언마다 상성을 따로 조회하지 않고 포지션 전체를 한 번에 읽어 챔피언별로 묶는다
        Map<Long, List<ChampionMatchUpStat>> matchUps = championMatchUpStatRepository
                .findBySnapshotIdAndTeamPosition(snapshotId, teamPosition).stream()
                .collect(Collectors.groupingBy(ChampionMatchUpStat::getChampionId));

        return stats.stream()
                .map(stat -> toTierResponse(stat, championMap, matchUps.getOrDefault(stat.getChampionId(), List.of())))
                .toList();
    }

    public List<AnalysisChampionDetailResponse> getChampionDetail(String championName) {
        return cached("detail:" + championName, () -> computeGetChampionDetail(championName));
    }

    private List<AnalysisChampionDetailResponse> computeGetChampionDetail(String championName) {
        Champion champion = findChampion(championName);
        String snapshotId = findActiveSnapshotId().orElse(null);
        if (snapshotId == null) {
            return List.of();
        }

        List<ChampionPositionStat> stats = championPositionStatRepository
                .findBySnapshotIdAndChampionId(snapshotId, champion.getId())
                .stream()
                .sorted(Comparator.comparing(
                        ChampionPositionStat::getGames,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ))
                .toList();

        int totalGames = stats.stream()
                .mapToInt(stat -> stat.getGames() == null ? 0 : stat.getGames())
                .sum();
        // 포지션마다 같은 조회를 반복하지 않도록 챔피언 전체와 이 챔피언의 통계를 한 번씩만 읽는다
        Map<Long, Champion> championMap = findChampionMap();
        List<ChampionOptionStat> optionStats = championOptionStatRepository
                .findBySnapshotIdAndChampionIdOrderByIdAsc(snapshotId, champion.getId());
        List<ChampionRuneStat> runeStatsAll = championRuneStatRepository
                .findBySnapshotIdAndChampionIdOrderByIdAsc(snapshotId, champion.getId());
        List<ChampionMatchUpStat> matchUpStats = championMatchUpStatRepository
                .findBySnapshotIdAndChampionIdOrderByIdAsc(snapshotId, champion.getId());

        return stats.stream()
                .map(stat -> toChampionDetailResponse(
                        snapshotId, champion, stat, totalGames, championMap, optionStats, runeStatsAll, matchUpStats))
                .toList();
    }

    public Queue<ChampionNameResDto> getAllChampionsName() {
        return cached("names", () -> computeGetAllChampionsName());
    }

    private Queue<ChampionNameResDto> computeGetAllChampionsName() {
        Queue<ChampionNameResDto> response = new LinkedList<>();
        championRepository.findAll().stream()
                .sorted(Comparator.comparing(Champion::getNameKo, Comparator.nullsLast(String::compareTo)))
                .map(ChampionNameResDto::of)
                .forEach(response::add);

        return response;
    }

    public List<ChampionPositionStatResponse> getChampionStats(
            String position,
            ChampionTier tier
    ) {
        return cached("stats:" + position + ":" + tier, () -> computeChampionStats(position, tier));
    }

    private List<ChampionPositionStatResponse> computeChampionStats(
            String position,
            ChampionTier tier
    ) {
        return findActiveStats().stream()
                .filter(stat -> matchesPosition(stat, position))
                .filter(stat -> tier == null || stat.getTier() == tier)
                .sorted(Comparator.comparing((ChampionPositionStat stat) -> stat.getTier() == null)
                        .thenComparing(
                        ChampionPositionStat::getTierScore,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ))
                .map(ChampionPositionStatResponse::from)
                .toList();
    }

    public List<ChampionPositionStatResponse> getChampionStatsByChampion(
            Long championId
    ) {
        return cached("statsByChampion:" + championId, () -> computeChampionStatsByChampion(championId));
    }

    private List<ChampionPositionStatResponse> computeChampionStatsByChampion(
            Long championId
    ) {
        return findActiveStats().stream()
                .filter(stat -> stat.getChampionId().equals(championId))
                .sorted(Comparator.comparing((ChampionPositionStat stat) -> stat.getTier() == null)
                        .thenComparing(
                        ChampionPositionStat::getTierScore,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ))
                .map(ChampionPositionStatResponse::from)
                .toList();
    }

    private List<ChampionPositionStat> findActiveStats() {
        return findActiveSnapshotId()
                .map(championPositionStatRepository::findBySnapshotId)
                .orElse(List.of());
    }

    private boolean matchesPosition(ChampionPositionStat stat, String position) {
        return position == null
                || position.isBlank()
                || stat.getTeamPosition().equalsIgnoreCase(toTeamPosition(position));
    }

    private Optional<String> findActiveSnapshotId() {
        return championAnalysisSnapshotRepository.findByActiveTrue()
                .map(ChampionAnalysisSnapshot::getSnapshotId);
    }

    private Map<Long, Champion> findChampionMap() {
        return championRepository.findAll().stream()
                .collect(Collectors.toMap(Champion::getId, Function.identity()));
    }

    private Champion findChampion(String championName) {
        return championRepository.findByNameEn(championName)
                .or(() -> championRepository.findByNameKo(championName))
                .orElseThrow(() -> new CannotFoundChampion(championName + "라는 이름의 챔피언은 존재하지 않습니다"));
    }

    private AnalysisTierResponse toTierResponse(
            ChampionPositionStat stat,
            Map<Long, Champion> championMap,
            List<ChampionMatchUpStat> matchUps
    ) {
        Champion champion = championMap.get(stat.getChampionId());
        List<CounterChampionResDto> counters = findCounterChampions(
                stat.getChampionId(),
                matchUps,
                championMap,
                3
        );

        return new AnalysisTierResponse(
                championId(champion, stat.getChampionId()),
                championNameKo(champion, stat.getChampionId()),
                championNameEn(champion, stat.getChampionId()),
                championImageFull(champion),
                championVersion(champion),
                tierNumber(stat),
                integer(stat.getTierScore()),
                integer(stat.getTierScore()) - 50,
                floatValue(stat.getPickRate()),
                floatValue(stat.getWinRate()),
                stat.getGames(),
                counters
        );
    }

    private AnalysisChampionDetailResponse toChampionDetailResponse(
            String snapshotId,
            Champion champion,
            ChampionPositionStat stat,
            int totalGames,
            Map<Long, Champion> championMap,
            List<ChampionOptionStat> optionStats,
            List<ChampionRuneStat> allRuneStats,
            List<ChampionMatchUpStat> allMatchUps
    ) {
        String position = stat.getTeamPosition();
        List<ChampionOptionStat> itemStats = optionStats.stream()
                .filter(option -> position.equals(option.getTeamPosition()) && option.getOptionType() == ChampionOptionType.ITEM)
                .sorted(Comparator.comparing(
                        ChampionOptionStat::getGames,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ))
                .toList();

        List<ChampionOptionStat> spellStats = optionStats.stream()
                .filter(option -> position.equals(option.getTeamPosition()) && option.getOptionType() == ChampionOptionType.SPELL)
                .sorted(Comparator.comparing(
                        ChampionOptionStat::getGames,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ))
                .toList();

        List<ChampionRuneStat> runeStats = allRuneStats.stream()
                .filter(rune -> position.equals(rune.getTeamPosition()))
                .sorted(Comparator.comparing(
                        ChampionRuneStat::getGames,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ))
                .toList();

        List<ChampionMatchUpStat> matchUps = allMatchUps.stream()
                .filter(matchUp -> position.equals(matchUp.getTeamPosition()))
                .toList();

        List<AnalysisChampionDetailWith> relativeWinRate = findMatchUps(
                matchUps,
                championMap,
                Comparator.comparing(ChampionMatchUpStat::getWinRate, Comparator.nullsLast(BigDecimal::compareTo))
        );

        List<AnalysisChampionDetailWith> favorableMatchUps = findMatchUps(
                matchUps,
                championMap,
                Comparator.comparing(
                        ChampionMatchUpStat::getWinRate,
                        Comparator.nullsLast(Comparator.reverseOrder())
                )
        );

        AnalysisChampionDetailChampInfo info = new AnalysisChampionDetailChampInfo(
                champion.getId(),
                champion.getNameKo(),
                champion.getNameEn(),
                champion.getImageFull(),
                champion.getVersion(),
                tierNumber(stat),
                floatValue(stat.getWinRate()),
                floatValue(stat.getPickRate()),
                0.0f,
                stat.getGames(),
                totalGames <= 0 ? 0.0f : stat.getGames() * 100.0f / totalGames
        );

        AnalysisChampionDetailBuild build = new AnalysisChampionDetailBuild(
                toLegacyPosition(stat.getTeamPosition()),
                itemId(itemStats, 0),
                itemId(itemStats, 1),
                itemId(itemStats, 2),
                itemId(itemStats, 3),
                itemId(itemStats, 4),
                itemId(itemStats, 5),
                spellId(spellStats, 0, true),
                spellId(spellStats, 0, false),
                spellId(spellStats, 1, true),
                spellId(spellStats, 1, false),
                toPerks(runeStats),
                itemStats.stream()
                        .limit(3)
                        .map(this::toOptionStatResponse)
                        .toList(),
                spellStats.stream()
                        .limit(2)
                        .map(this::toOptionStatResponse)
                        .toList()
        );

        return new AnalysisChampionDetailResponse(
                info,
                build,
                new AnalysisChampionDetailList(relativeWinRate),
                new AnalysisChampionDetailList(favorableMatchUps)
        );
    }

    private List<CounterChampionResDto> findCounterChampions(
            Long championId,
            List<ChampionMatchUpStat> matchUps,
            Map<Long, Champion> championMap,
            int limit
    ) {
        return matchUps
                .stream()
                .sorted(Comparator.comparing(
                        ChampionMatchUpStat::getWinRate,
                        Comparator.nullsLast(BigDecimal::compareTo)
                ))
                .limit(limit)
                .map(matchUp -> {
                    Champion opponent = championMap.get(matchUp.getOpponentChampionId());
                    return CounterChampionResDto.builder()
                            .championId(championId(opponent, matchUp.getOpponentChampionId()))
                            .championNameEn(championNameEn(opponent, matchUp.getOpponentChampionId()))
                            .championImageFull(championImageFull(opponent))
                            .championImgUrl(championNameEn(opponent, matchUp.getOpponentChampionId()) + ".png")
                            .build();
                })
                .toList();
    }

    private List<AnalysisChampionDetailWith> findMatchUps(
            List<ChampionMatchUpStat> matchUps,
            Map<Long, Champion> championMap,
            Comparator<ChampionMatchUpStat> comparator
    ) {
        return matchUps
                .stream()
                .sorted(comparator)
                .limit(10)
                .map(matchUp -> {
                    Champion opponent = championMap.get(matchUp.getOpponentChampionId());
                    return new AnalysisChampionDetailWith(
                            championId(opponent, matchUp.getOpponentChampionId()),
                            championNameKo(opponent, matchUp.getOpponentChampionId()),
                            championNameEn(opponent, matchUp.getOpponentChampionId()),
                            championImageFull(opponent),
                            matchUp.getGames(),
                            floatValue(matchUp.getWinRate())
                    );
                })
                .toList();
    }

    private String toTeamPosition(String position) {
        if (position == null) {
            return "";
        }

        return switch (position.trim().toLowerCase()) {
            case "top" -> "TOP";
            case "jug", "jungle" -> "JUNGLE";
            case "mid", "middle" -> "MIDDLE";
            case "adc", "bottom" -> "BOTTOM";
            case "sup", "support", "utility" -> "UTILITY";
            default -> position.trim().toUpperCase();
        };
    }

    private String toLegacyPosition(String teamPosition) {
        return switch (teamPosition) {
            case "TOP" -> "TOP";
            case "JUNGLE" -> "JUG";
            case "MIDDLE" -> "MID";
            case "BOTTOM" -> "ADC";
            case "UTILITY" -> "SUP";
            default -> teamPosition;
        };
    }

    private Integer tierNumber(ChampionPositionStat stat) {
        if (stat.getTier() == null) return null;
        return switch (stat.getTier()) {
            case OP -> 1;
            case TIER_1 -> 2;
            case TIER_2 -> 3;
            case TIER_3 -> 4;
            case TIER_4 -> 5;
        };
    }

    private Integer integer(BigDecimal value) {
        if (value == null) {
            return 0;
        }
        return value.setScale(0, RoundingMode.HALF_UP).intValue();
    }

    private Float floatValue(BigDecimal value) {
        return value == null ? 0.0f : value.floatValue();
    }

    private String championNameKo(Champion champion, Long championId) {
        return champion == null ? "Unknown-" + championId : champion.getNameKo();
    }

    private String championNameEn(Champion champion, Long championId) {
        return champion == null ? String.valueOf(championId) : champion.getNameEn();
    }

    private Long championId(Champion champion, Long fallbackChampionId) {
        return champion == null ? fallbackChampionId : champion.getId();
    }

    private String championImageFull(Champion champion) {
        return champion == null ? null : champion.getImageFull();
    }

    private String championVersion(Champion champion) {
        return champion == null ? null : champion.getVersion();
    }

    private Integer itemId(List<ChampionOptionStat> itemStats, int index) {
        if (index >= itemStats.size() || itemStats.get(index).getItemId() == null) {
            return 0;
        }
        return itemStats.get(index).getItemId().intValue();
    }

    private Integer spellId(List<ChampionOptionStat> spellStats, int index, boolean first) {
        if (index >= spellStats.size()) {
            return 0;
        }

        ChampionOptionStat stat = spellStats.get(index);
        Integer spellId = first ? stat.getSpell1Id() : stat.getSpell2Id();
        return spellId == null ? 0 : spellId;
    }

    private AnalysisOptionStatResponse toOptionStatResponse(ChampionOptionStat stat) {
        return new AnalysisOptionStatResponse(
                stat.getItemId() == null ? null : stat.getItemId().intValue(),
                stat.getSpell1Id(),
                stat.getSpell2Id(),
                stat.getGames(),
                floatValue(stat.getWinRate()),
                floatValue(stat.getPickRate())
        );
    }

    private AnalysisPerksResponse emptyPerks() {
        return new AnalysisPerksResponse(
                new AnalysisStatPerksResponse(0, 0, 0),
                new ArrayList<>()
        );
    }

    private AnalysisPerksResponse toPerks(List<ChampionRuneStat> runeStats) {
        if (runeStats.isEmpty()) {
            return emptyPerks();
        }

        ChampionRuneStat stat = runeStats.get(0);
        List<AnalysisStyleResponse> styles = new ArrayList<>();

        List<AnalysisSelectionResponse> primarySelections = selections(
                stat.getPrimaryPerk1(),
                stat.getPrimaryPerk2(),
                stat.getPrimaryPerk3(),
                stat.getPrimaryPerk4()
        );
        if (positive(stat.getPrimaryStyle()) && !primarySelections.isEmpty()) {
            styles.add(new AnalysisStyleResponse(
                    "primaryStyle",
                    stat.getPrimaryStyle(),
                    primarySelections
            ));
        }

        List<AnalysisSelectionResponse> subSelections = selections(
                stat.getSubPerk1(),
                stat.getSubPerk2()
        );
        if (positive(stat.getSubStyle()) && !subSelections.isEmpty()) {
            styles.add(new AnalysisStyleResponse(
                    "subStyle",
                    stat.getSubStyle(),
                    subSelections
            ));
        }

        return new AnalysisPerksResponse(
                new AnalysisStatPerksResponse(
                        zero(stat.getDefense()),
                        zero(stat.getFlex()),
                        zero(stat.getOffense())
                ),
                styles
        );
    }

    private List<AnalysisSelectionResponse> selections(Integer... perkIds) {
        List<AnalysisSelectionResponse> selections = new ArrayList<>();
        for (Integer perkId : perkIds) {
            if (positive(perkId)) {
                selections.add(new AnalysisSelectionResponse(perkId, 0, 0, 0));
            }
        }
        return selections;
    }

    private boolean positive(Integer value) {
        return value != null && value > 0;
    }

    private Integer zero(Integer value) {
        return value == null ? 0 : value;
    }
}
