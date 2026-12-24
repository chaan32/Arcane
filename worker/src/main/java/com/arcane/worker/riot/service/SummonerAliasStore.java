package com.arcane.worker.riot.service;

import com.arcane.worker.dataset.service.SummonerIdentityStore;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 키 2가 돌려주는 PUUID(별칭, summoner.puuid2)를 읽고 저장한다. */
@Component
class SummonerAliasStore {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    SummonerAliasStore(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    String findAlias(String puuid) {
        return jdbc.query("SELECT puuid2 FROM summoner WHERE puuid = ? AND puuid2 IS NOT NULL",
                (row, i) -> row.getString(1), puuid).stream().findFirst().orElse(null);
    }

    /** {gameName, tagLine}. 이름을 모르면 null. */
    String[] findRiotId(String puuid) {
        return jdbc.query("SELECT game_name, tag_line FROM summoner WHERE puuid = ? AND game_name IS NOT NULL AND tag_line IS NOT NULL",
                (row, i) -> new String[]{row.getString(1), row.getString(2)}, puuid).stream().findFirst().orElse(null);
    }

    int countAliased(Collection<String> puuids) {
        if (puuids.isEmpty()) {
            return 0;
        }
        Integer count = new NamedParameterJdbcTemplate(jdbc).queryForObject(
                "SELECT COUNT(*) FROM summoner WHERE puuid IN (:puuids) AND puuid2 IS NOT NULL",
                Map.of("puuids", List.copyOf(puuids)), Integer.class);
        return count == null ? 0 : count;
    }

    /** 비어 있을 때만 채운다. 이미 같은 값이면 성공, 다른 값이거나 다른 소환사가 쓰는 값이면 실패. */
    boolean bind(String puuid, String alias) {
        try {
            transaction.executeWithoutResult(ignored -> absorbPlaceholder(puuid, alias));
            if (jdbc.update("UPDATE summoner SET puuid2 = ? WHERE puuid = ? AND puuid2 IS NULL", alias, puuid) == 1) {
                return true;
            }
            return alias.equals(findAlias(puuid));
        } catch (DataAccessException duplicateOrUnavailable) {
            return false;
        }
    }

    /** 이름이 바뀌어 임시 행으로 따로 저장된 같은 사람의 경기를 옮기고 임시 행을 지운다. */
    private void absorbPlaceholder(String puuid, String alias) {
        Long placeholder = findId(SummonerIdentityStore.PLACEHOLDER + alias);
        Long target = placeholder == null ? null : findId(puuid);
        if (target == null || findAlias(puuid) != null) {
            return;
        }
        Integer sharedMatches = jdbc.queryForObject("""
                SELECT COUNT(*) FROM match_participant a JOIN match_participant b ON a.match_id = b.match_id
                WHERE a.summoner_id = ? AND b.summoner_id = ?
                """, Integer.class, placeholder, target);
        // 같은 경기에 둘 다 있으면 같은 사람이 아니다.
        if (sharedMatches == null || sharedMatches > 0) {
            return;
        }
        jdbc.update("UPDATE match_participant SET summoner_id = ? WHERE summoner_id = ?", target, placeholder);
        jdbc.update("DELETE FROM summoner WHERE id = ?", placeholder);
    }

    private Long findId(String puuid) {
        return jdbc.query("SELECT id FROM summoner WHERE puuid = ?", (row, i) -> row.getLong(1), puuid)
                .stream().findFirst().orElse(null);
    }
}
