package com.arcane.Arcane.web.Guide.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import jakarta.persistence.LockModeType;
import com.arcane.Arcane.web.Guide.domain.Guide;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface GuideRepository extends JpaRepository<Guide, Long> {
    @EntityGraph(attributePaths = {"author", "champion"})
    List<Guide> findByChampionIdOrderByUpdatedAtDesc(Long championId);

    @EntityGraph(attributePaths = {"author", "champion"})
    List<Guide> findAllByOrderByUpdatedAtDesc();

    @EntityGraph(attributePaths = {"author", "champion"})
    Page<Guide> findAllByOrderByUpdatedAtDescIdDesc(Pageable pageable);

    @EntityGraph(attributePaths = {"author", "champion"})
    Page<Guide> findByChampionIdOrderByUpdatedAtDescIdDesc(Long championId, Pageable pageable);

    @EntityGraph(attributePaths = {"author", "champion"})
    List<Guide> findByIdIn(Collection<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from Guide g where g.id = :id")
    Optional<Guide> findForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from Guide g where g.contentId is null order by g.id")
    List<Guide> findLegacyForUpdate(Pageable page);

    @Modifying
    @Query("update Guide g set g.contentId = :contentId, g.legacyContent = '' where g.id = :id and g.contentId is null")
    int migrateContent(@Param("id") Long id, @Param("contentId") String contentId);

    long countByContentIdIsNull();

    @Modifying
    @Query("update Guide g set g.summary = :summary where g.id = :id and g.summary is null")
    int updateSummary(@Param("id") Long id, @Param("summary") String summary);

    @Modifying
    @Query("update Guide g set g.views = g.views + 1 where g.id = :id")
    int incrementViews(@Param("id") Long id);

    @Modifying
    @Query("update Guide g set g.likes = g.likes + 1 where g.id = :id")
    int incrementLikes(@Param("id") Long id);

    @Modifying
    @Query("update Guide g set g.dislikes = g.dislikes + 1 where g.id = :id")
    int incrementDislikes(@Param("id") Long id);

    @Query(value = """
            SELECT g.* FROM guide g JOIN champion c ON c.id = g.champion_id
            WHERE LOWER(g.title) LIKE :pattern ESCAPE '!'
               OR LOWER(c.name_ko) LIKE :pattern ESCAPE '!'
               OR LOWER(c.name_en) LIKE :pattern ESCAPE '!'
               OR (g.content_id IS NULL AND LOWER(g.content) LIKE :pattern ESCAPE '!')
               OR g.content_id IN (:contentIds)
            ORDER BY g.updated_at DESC, g.id DESC
            """, countQuery = """
            SELECT COUNT(*) FROM guide g JOIN champion c ON c.id = g.champion_id
            WHERE LOWER(g.title) LIKE :pattern ESCAPE '!'
               OR LOWER(c.name_ko) LIKE :pattern ESCAPE '!'
               OR LOWER(c.name_en) LIKE :pattern ESCAPE '!'
               OR (g.content_id IS NULL AND LOWER(g.content) LIKE :pattern ESCAPE '!')
               OR g.content_id IN (:contentIds)
            """, nativeQuery = true)
    Page<Guide> searchByTitleContentOrChampion(@Param("pattern") String pattern,
                                               @Param("contentIds") Collection<String> contentIds,
                                               Pageable pageable);

    long countByTitleStartingWith(String titlePrefix);
}
