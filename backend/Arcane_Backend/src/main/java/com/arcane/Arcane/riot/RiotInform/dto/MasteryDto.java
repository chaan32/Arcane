package com.arcane.Arcane.riot.RiotInform.dto;

import lombok.Data;

@Data
public class MasteryDto {
    private String championName;
    private Long championId;
    private Long sourceChampionId;
    private Long championPoints;
    private Long championLevel;
}
