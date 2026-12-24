package com.arcane.Arcane.riot.Data.Champion;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
class ChampionIdAliasesTest {
    @Test void mapsVerifiedVariantsAndPreservesUnknownIds() {
        assertThat(ChampionIdAliases.canonical(60019L)).isEqualTo(19L);
        assertThat(ChampionIdAliases.canonical(60067L)).isEqualTo(67L);
        assertThat(ChampionIdAliases.canonical(60117L)).isEqualTo(117L);
        assertThat(ChampionIdAliases.canonical(19L)).isEqualTo(19L);
        assertThat(ChampionIdAliases.canonical(69999L)).isEqualTo(69999L);
        assertThat(ChampionIdAliases.canonical(null)).isNull();
    }
}
