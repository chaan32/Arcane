package com.arcane.Arcane.web.Reaction;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
class ReactionDao {
    private final JdbcTemplate jdbc;

    boolean claim(String key) {
        return jdbc.update("INSERT IGNORE INTO reaction_claim (claim_key) VALUES (?)", key) == 1;
    }
}
