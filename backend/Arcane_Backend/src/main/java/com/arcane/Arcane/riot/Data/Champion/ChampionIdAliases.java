package com.arcane.Arcane.riot.Data.Champion;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
/** Verified CommunityDragon Jade aliases; never inferred by arithmetic. */
public final class ChampionIdAliases {
    private static final Map<String, Long> ALIASES = load();
    private ChampionIdAliases() {}
    public static Long canonical(Long id) { return id == null ? null : ALIASES.getOrDefault(id.toString(), id); }
    private static Map<String, Long> load() {
        try (var stream = ChampionIdAliases.class.getResourceAsStream("/champion-id-aliases.json")) {
            if (stream == null) throw new IllegalStateException("Champion alias resource missing");
            return Map.copyOf(new ObjectMapper().readValue(stream, new TypeReference<Map<String, Long>>() {}));
        } catch (Exception e) { throw new ExceptionInInitializerError(e); }
    }
}
