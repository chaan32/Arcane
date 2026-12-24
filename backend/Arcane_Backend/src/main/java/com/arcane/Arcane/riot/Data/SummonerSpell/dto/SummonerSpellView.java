package com.arcane.Arcane.riot.Data.SummonerSpell.dto;

import com.arcane.Arcane.riot.Data.SummonerSpell.SmmrSpell;

import java.time.LocalDateTime;

public record SummonerSpellView(Long spellId, String name, String description, String imageFull,
                                String version, Boolean active, LocalDateTime updatedAt) {
    public static SummonerSpellView from(SmmrSpell spell) {
        return new SummonerSpellView(spell.getSpellId(), spell.getName(), spell.getDescription(),
                spell.getImageFull(), spell.getVersion(), spell.getActive(), spell.getUpdatedAt());
    }
}
