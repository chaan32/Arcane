package com.arcane.Arcane.riot.analysis.dto;

import com.arcane.Arcane.riot.analysis.domain.ChampionPositionStat;
import com.arcane.Arcane.riot.analysis.domain.ChampionTier;
import com.arcane.Arcane.web.Statistics.dto.CounterChampionResDto;

import java.math.BigDecimal;
import java.util.List;

public final class AnalysisResponses {
    private AnalysisResponses() {}

    public record AnalysisTierResponse(
            Long championId,
            String championName,
            String championNameEn,
            String championImageFull,
            String version,
            Integer tier,
            Integer score,
            Integer scoreDiff,
            Float pickRate,
            Float winRate,
            Integer games,
            List<CounterChampionResDto> counterChampions
    ) {
    }

    public record AnalysisChampionDetailResponse(
            AnalysisChampionDetailChampInfo detailChampInfo,
            AnalysisChampionDetailBuild detailChampBuild,
            AnalysisChampionDetailList relativeWinRate,
            AnalysisChampionDetailList synergyChampion
    ) {
    }

    public record AnalysisChampionDetailChampInfo(
            Long championId,
            String championName,
            String championNameEn,
            String championImageFull,
            String version,
            Integer tier,
            Float winRate,
            Float pickRate,
            Float banRate,
            Integer gameCount,
            Float percent
    ) {
    }

    public record AnalysisChampionDetailBuild(
            String lane,
            Integer item01,
            Integer item02,
            Integer item03,
            Integer item04,
            Integer item05,
            Integer item06,
            Integer summoner1Id,
            Integer summoner2Id,
            Integer summoner3Id,
            Integer summoner4Id,
            AnalysisPerksResponse perks,
            List<AnalysisOptionStatResponse> topItems,
            List<AnalysisOptionStatResponse> topSummonerSpells
    ) {
    }

    public record AnalysisOptionStatResponse(
            Integer itemId,
            Integer spell1Id,
            Integer spell2Id,
            Integer games,
            Float winRate,
            Float pickRate
    ) {
    }

    public record AnalysisPerksResponse(
            AnalysisStatPerksResponse statPerks,
            List<AnalysisStyleResponse> styles
    ) {
    }

    public record AnalysisStatPerksResponse(
            Integer defense,
            Integer flex,
            Integer offense
    ) {
    }

    public record AnalysisStyleResponse(
            String description,
            Integer style,
            List<AnalysisSelectionResponse> selections
    ) {
    }

    public record AnalysisSelectionResponse(
            Integer perk,
            Integer var1,
            Integer var2,
            Integer var3
    ) {
    }

    public record AnalysisChampionDetailList(
            List<AnalysisChampionDetailWith> champions
    ) {
    }

    public record AnalysisChampionDetailWith(
            Long championId,
            String championName,
            String championNameEn,
            String championImageFull,
            Integer gameCount,
            Float winRate
    ) {
    }

    public record ChampionPositionStatResponse(
            String snapshotId,
            Long championId,
            Integer queueId,
            String teamPosition,
            Integer games,
            Integer wins,
            Integer losses,
            BigDecimal winRate,
            BigDecimal adjustedWinRate,
            BigDecimal pickRate,
            BigDecimal recencyScore,
            BigDecimal frequencyScore,
            BigDecimal performanceScore,
            BigDecimal tierScore,
            ChampionTier tier,
            String tierLabel,
            BigDecimal avgKills,
            BigDecimal avgDeaths,
            BigDecimal avgAssists,
            BigDecimal avgKda,
            BigDecimal avgCs,
            BigDecimal avgDamageDealt,
            BigDecimal avgDamageTaken,
            BigDecimal avgVisionScore
    ) {
        public static ChampionPositionStatResponse from(ChampionPositionStat stat) {
            ChampionTier tier = stat.getTier();

            return new ChampionPositionStatResponse(
                    stat.getSnapshotId(),
                    stat.getChampionId(),
                    stat.getQueueId(),
                    stat.getTeamPosition(),
                    stat.getGames(),
                    stat.getWins(),
                    stat.getLosses(),
                    stat.getWinRate(),
                    stat.getAdjustedWinRate(),
                    stat.getPickRate(),
                    stat.getRecencyScore(),
                    stat.getFrequencyScore(),
                    stat.getPerformanceScore(),
                    stat.getTierScore(),
                    tier,
                    tier == null ? null : tier.getLabel(),
                    stat.getAvgKills(),
                    stat.getAvgDeaths(),
                    stat.getAvgAssists(),
                    stat.getAvgKda(),
                    stat.getAvgCs(),
                    stat.getAvgDamageDealt(),
                    stat.getAvgDamageTaken(),
                    stat.getAvgVisionScore()
            );
        }
    }
}
