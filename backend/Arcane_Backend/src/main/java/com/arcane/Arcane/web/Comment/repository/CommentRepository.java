package com.arcane.Arcane.web.Comment.repository;

import com.arcane.Arcane.web.Comment.domain.Comment;
import com.arcane.Arcane.web.Guide.domain.Guide;
import com.arcane.Arcane.web.PatchNote.domain.PatchNote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
@Repository
public interface CommentRepository extends JpaRepository<Comment, Long> {
    @EntityGraph(attributePaths = "author")
    List<Comment> findByPatchNote(PatchNote patchNote);
    @EntityGraph(attributePaths = "author")
    List<Comment> findByGuide(Guide guide);

    @Modifying
    @Query("update Comment c set c.likes = c.likes + 1 where c.id = :id")
    int incrementLikes(@Param("id") Long id);

    @Modifying
    @Query("update Comment c set c.dislikes = c.dislikes + 1 where c.id = :id")
    int incrementDislikes(@Param("id") Long id);
}
