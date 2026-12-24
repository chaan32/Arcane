package com.arcane.worker.dataset.service;

import com.arcane.worker.common.redis.SummonerCreationLock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;

@Repository
public class SummonerIdentityStore {
    /** 키 1 번호를 아직 모르는 소환사의 임시 puuid. Riot 번호에는 ':'가 없어 겹치지 않는다. 백엔드 Summoner와 같은 값이다. */
    public static final String PLACEHOLDER = "k2:";

    private final JdbcTemplate jdbc;
    private final SummonerCreationLock lock;
    private final TransactionTemplate creationTransaction;

    public SummonerIdentityStore(JdbcTemplate jdbc, SummonerCreationLock lock, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.lock = lock;
        this.creationTransaction = new TransactionTemplate(transactionManager);
        this.creationTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Optional<Long> findId(String puuid) {
        return jdbc.query("SELECT id FROM summoner WHERE puuid = ?", (row, rowNum) -> row.getLong("id"), puuid)
                .stream().findFirst();
    }

    public Long findOrCreate(String puuid, String gameName, String tagLine) {
        return findId(puuid).orElseGet(() -> lock.execute(puuid, () ->
                findId(puuid).orElseGet(() -> creationTransaction.execute(ignored ->
                        insertAndResolve(puuid, gameName, tagLine)))));
    }

    private Long insertAndResolve(String puuid, String gameName, String tagLine) {
        String trimmedGameName = gameName == null ? null : gameName.replace(" ", "");
        String alias = puuid.startsWith(PLACEHOLDER) ? puuid.substring(PLACEHOLDER.length()) : null;
        Long linked = linkByRiotId(puuid, alias, gameName, tagLine, trimmedGameName);
        if (linked != null) {
            return linked;
        }
        jdbc.update("""
                INSERT IGNORE INTO summoner (puuid, puuid2, game_name, tag_line, trimmed_game_name, create_at, update_at)
                VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, puuid, alias, gameName, tagLine, trimmedGameName);
        return jdbc.queryForObject("SELECT id FROM summoner WHERE puuid = ?", Long.class, puuid);
    }

    /** 다른 키로 이미 저장된 같은 사람을 찾아 빠진 번호를 채운다. 이름과 태그가 정확히 같은 후보가 한 명일 때만 연결한다. */
    private Long linkByRiotId(String puuid, String alias, String gameName, String tagLine, String trimmedGameName) {
        if (gameName == null || gameName.isBlank() || tagLine == null || tagLine.isBlank()) {
            return null;
        }
        List<Long> candidates = jdbc.query("""
                SELECT id FROM summoner
                WHERE trimmed_game_name = ? AND tag_line = ? AND BINARY game_name = ? AND BINARY tag_line = ?
                  AND """ + (alias == null ? " puuid LIKE 'k2:%'" : " puuid2 IS NULL") + " LIMIT 2",
                (row, rowNum) -> row.getLong("id"), trimmedGameName, tagLine, gameName, tagLine);
        if (candidates.size() != 1) {
            return null;
        }
        Long id = candidates.getFirst();
        int linked = alias == null
                ? jdbc.update("UPDATE summoner SET puuid = ? WHERE id = ? AND puuid LIKE 'k2:%'", puuid, id)
                : jdbc.update("UPDATE summoner SET puuid2 = ? WHERE id = ? AND puuid2 IS NULL", alias, id);
        return linked == 1 ? id : null;
    }
}
