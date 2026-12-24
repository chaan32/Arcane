package com.arcane.Arcane.riot.Data.Champion.dto;

import com.arcane.Arcane.riot.Data.Champion.*;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.stream.Collectors;

@Getter
@NoArgsConstructor
public class ChampionReturnDto {
    private Long id;
    private String nameEn;
    private String nameKo;
    private String title;
    private String blurb;
    private String imageFull;
    private String version;
    private List<String> tags;

    private InfoDto info;
    private StatsDto stats;
    private PassiveDto passive;

    private List<SpellDto> spells;
    private List<SkinDto> skins;


    public ChampionReturnDto(Champion entity) {
        this.id = entity.getId();
        this.nameEn = entity.getNameEn();
        this.nameKo = entity.getNameKo();
        this.title = entity.getTitle();
        this.blurb = entity.getBlurb();
        this.imageFull = entity.getImageFull();
        this.version = entity.getVersion();

        if (entity.getTags() != null) {
            this.tags = List.of(entity.getTags().split(","));
        }

        this.info = InfoDto.from(entity.getInfo());
        this.stats = StatsDto.from(entity.getStats());
        this.passive = PassiveDto.from(entity.getPassive());

        this.spells = entity.getSpells().stream()
                .map(SpellDto::new)
                .collect(Collectors.toList());


        this.skins = entity.getSkins().stream()
                .map(SkinDto::new)
                .collect(Collectors.toList());
    }

    public record InfoDto(Byte attack, Byte defense, Byte magic, Byte difficulty) {
        static InfoDto from(ChampionInfo value) {
            return value == null ? null : new InfoDto(value.getAttack(), value.getDefense(),
                    value.getMagic(), value.getDifficulty());
        }
    }

    public record PassiveDto(String name, String description, String imageFull) {
        static PassiveDto from(ChampionPassive value) {
            return value == null ? null : new PassiveDto(value.getName(), value.getDescription(), value.getImageFull());
        }
    }

    public record StatsDto(
            Double hp,
            @JsonProperty("hpperlevel") Double hpPerLevel,
            Double mp,
            @JsonProperty("mpperlevel") Double mpPerLevel,
            @JsonProperty("movespeed") Double moveSpeed,
            Double armor,
            @JsonProperty("armorperlevel") Double armorPerLevel,
            @JsonProperty("spellblock") Double spellBlock,
            @JsonProperty("spellblockperlevel") Double spellBlockPerLevel,
            @JsonProperty("attackrange") Double attackRange,
            @JsonProperty("hpregen") Double hpRegen,
            @JsonProperty("hpregenperlevel") Double hpRegenPerLevel,
            @JsonProperty("mpregen") Double mpRegen,
            @JsonProperty("mpregenperlevel") Double mpRegenPerLevel,
            Double crit,
            @JsonProperty("critperlevel") Double critPerLevel,
            @JsonProperty("attackdamage") Double attackDamage,
            @JsonProperty("attackdamageperlevel") Double attackDamagePerLevel,
            @JsonProperty("attackspeedperlevel") Double attackSpeedPerLevel,
            @JsonProperty("attackspeed") Double attackSpeed
    ) {
        static StatsDto from(ChampionStats value) {
            return value == null ? null : new StatsDto(
                    value.getHp(),
                    value.getHpPerLevel(),
                    value.getMp(),
                    value.getMpPerLevel(),
                    value.getMoveSpeed(),
                    value.getArmor(),
                    value.getArmorPerLevel(),
                    value.getSpellBlock(),
                    value.getSpellBlockPerLevel(),
                    value.getAttackRange(),
                    value.getHpRegen(),
                    value.getHpRegenPerLevel(),
                    value.getMpRegen(),
                    value.getMpRegenPerLevel(),
                    value.getCrit(),
                    value.getCritPerLevel(),
                    value.getAttackDamage(),
                    value.getAttackDamagePerLevel(),
                    value.getAttackSpeedPerLevel(),
                    value.getAttackSpeed()
            );
        }
    }

    // 스펠
    @Getter
    public static class SpellDto {
        private String id;
        private String name;
        private String description;
        private String spellKey;
        private String imageFull;
        private String version;
        private String cooldown;
        private String cost;

        public SpellDto(ChampionSpell spell) {
            this.id = spell.getSpellId();
            this.name = spell.getName();
            this.description = spell.getDescription();
            this.spellKey = spell.getSpellKey();
            this.imageFull = spell.getImageFull();
            this.version = spell.getVersion();
            this.cooldown = spell.getCooldownBurn();
            this.cost = spell.getCostBurn();
        }
    }

    // 스킨
    @Getter
    public static class SkinDto {
        private String id;
        private int num;
        private String name;
        private boolean chromas;

        public SkinDto(ChampionSkin skin) {
            this.id = skin.getSkinId();
            this.num = skin.getNum();
            this.name = skin.getName();
            this.chromas = skin.isChromas();
        }
    }
}
