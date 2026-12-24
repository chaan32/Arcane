package com.arcane.Arcane.web.PatchNote.repository;

import com.arcane.Arcane.web.PatchNote.domain.PatchNote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PatchNoteRepository extends JpaRepository<PatchNote, Long> {
    @Modifying
    @Query("update PatchNote p set p.views = p.views + 1 where p.id = :id")
    int incrementViews(@Param("id") Long id);

    @Modifying
    @Query("update PatchNote p set p.likes = p.likes + 1 where p.id = :id")
    int incrementLikes(@Param("id") Long id);

    @Modifying
    @Query("update PatchNote p set p.dislikes = p.dislikes + 1 where p.id = :id")
    int incrementDislikes(@Param("id") Long id);
}
