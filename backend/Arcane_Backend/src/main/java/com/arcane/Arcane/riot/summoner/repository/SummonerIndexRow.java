package com.arcane.Arcane.riot.summoner.repository;

import java.time.LocalDateTime;

public interface SummonerIndexRow {
    Long getId();
    String getPuuid();
    String getGameName();
    String getTrimmedGameName();
    String getTagLine();
    Integer getIconId();
    Integer getLevel();
    String getSoloRankTier();
    Integer getSoloRankLP();
    LocalDateTime getUpdatedAt();
}
