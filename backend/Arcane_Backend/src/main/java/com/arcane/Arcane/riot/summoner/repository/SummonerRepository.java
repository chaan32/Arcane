package com.arcane.Arcane.riot.summoner.repository;

import com.arcane.Arcane.riot.summoner.domain.Summoner;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SummonerRepository extends JpaRepository<Summoner, Long> {
    @Query("select coalesce(max(s.id), 0) from Summoner s")
    long findMaxId();

    List<SummonerIndexRow> findByIdGreaterThanAndIdLessThanEqualOrderByIdAsc(
            Long afterId, Long upperId, Pageable pageable);

    List<Summoner> findAllByTrimmedGameNameAndTagLineOrderByIdAsc(String gameName, String tagLine);

    /** 이름이 같은 행이 둘이면 실제 번호가 있는 쪽을 쓴다. */
    default Optional<Summoner> findSummonerByTrimmedGameNameAndTagLine(String gameName, String tagLine) {
        List<Summoner> found = findAllByTrimmedGameNameAndTagLineOrderByIdAsc(gameName, tagLine);
        return found.stream().filter(summoner -> !summoner.hasPlaceholderPuuid()).findFirst()
                .or(() -> found.stream().findFirst());
    }

    @Query(value = """
            SELECT id FROM summoner
            WHERE trimmed_game_name = :trimmed AND tag_line = :tag
              AND BINARY game_name = :name AND BINARY tag_line = :tag AND puuid LIKE 'k2:%'
            LIMIT 2
            """, nativeQuery = true)
    List<Long> findPlaceholderIds(@Param("trimmed") String trimmed, @Param("name") String name, @Param("tag") String tag);

    /** 임시 puuid를 실제 번호로 바꾼다. 그 번호를 쓰는 행이 이미 있으면 0. */
    @Modifying(clearAutomatically = true)
    @Transactional
    @Query(value = "UPDATE IGNORE summoner SET puuid = :puuid WHERE id = :id AND puuid LIKE 'k2:%'", nativeQuery = true)
    int claimPlaceholder(@Param("id") Long id, @Param("puuid") String puuid);

    List<Summoner> findAllByPuuidOrderByIdAsc(String puuid);

    default Optional<Summoner> findSummonerByPuuid(String puuid) {
        return findAllByPuuidOrderByIdAsc(puuid).stream().findFirst();
    }

    List<Summoner> findByPuuid2In(Collection<String> puuids);

    @Modifying(clearAutomatically = true)
    @Transactional
    @Query("update Summoner s set s.puuid2 = :puuid where s.id = :id and (s.puuid2 is null or s.puuid2 = :puuid)")
    int bindSecondPuuid(@Param("id") Long id, @Param("puuid") String puuid);

    List<Summoner> findByGameNameContainingIgnoreCase(String keyword);
    List<Summoner> findByGameNameContainingIgnoreCaseAndTagLineContainingIgnoreCase(String gameName, String tagLine);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            INSERT IGNORE INTO summoner (
                trimmed_game_name,
                game_name,
                tag_line,
                puuid,
                icon,
                level,
                solo_rank_tier,
                solo_rank_lp,
                solo_rank_win,
                solo_rank_defeat,
                flex_rank_tier,
                flex_ranklp,
                flex_rank_win,
                flex_rank_defeat,
                create_at,
                update_at
            ) VALUES (
                :#{#summoner.trimmedGameName},
                :#{#summoner.gameName},
                :#{#summoner.tagLine},
                :#{#summoner.puuid},
                :#{#summoner.iconId},
                :#{#summoner.level},
                :#{#summoner.soloRankTier},
                :#{#summoner.soloRankLP},
                :#{#summoner.soloRankWin},
                :#{#summoner.soloRankDefeat},
                :#{#summoner.flexRankTier},
                :#{#summoner.flexRankLP},
                :#{#summoner.flexRankWin},
                :#{#summoner.flexRankDefeat},
                CURRENT_TIMESTAMP,
                CURRENT_TIMESTAMP
            )
            """, nativeQuery = true)
    int insertIgnore(@Param("summoner") Summoner summoner);
}
