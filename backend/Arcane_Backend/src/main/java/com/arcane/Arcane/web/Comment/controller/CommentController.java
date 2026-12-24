package com.arcane.Arcane.web.Comment.controller;

import com.arcane.Arcane.common.Exception.Normal.CannotFoundGuide;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundPatchNote;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundUser;
import com.arcane.Arcane.web.Comment.dto.CommentDto;
import com.arcane.Arcane.web.Comment.service.CommentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
public class CommentController {
    private final CommentService comments;

    @PostMapping("/comment/write/patchNote/{id}")
    public CommentDto.CommentResponse writeNote(@PathVariable Long id, @AuthenticationPrincipal String loginId,
            @RequestBody CommentDto.CommentRequest request) throws CannotFoundUser, CannotFoundPatchNote {
        return comments.writePatchNote(id, request, loginId);
    }

    @PostMapping("/comment/write/guide/{id}")
    public CommentDto.CommentResponse writeGuide(@PathVariable Long id, @AuthenticationPrincipal String loginId,
            @RequestBody CommentDto.CommentRequest request) throws CannotFoundUser, CannotFoundGuide {
        return comments.writeGuide(id, request, loginId);
    }

    @PostMapping("/guides/{id}/comments")
    public ResponseEntity<CommentDto.CommentResponse> createGuideComment(@PathVariable Long id,
            @AuthenticationPrincipal String loginId, @Valid @RequestBody CommentDto.CommentRequest request)
            throws CannotFoundUser, CannotFoundGuide {
        return createdResponse(comments.writeGuide(id, request, loginId));
    }

    @PostMapping("/patch-notes/{id}/comments")
    public ResponseEntity<CommentDto.CommentResponse> createPatchNoteComment(@PathVariable Long id,
            @AuthenticationPrincipal String loginId, @Valid @RequestBody CommentDto.CommentRequest request)
            throws CannotFoundUser, CannotFoundPatchNote {
        return createdResponse(comments.writePatchNote(id, request, loginId));
    }

    private ResponseEntity<CommentDto.CommentResponse> createdResponse(CommentDto.CommentResponse created) {
        var location = ServletUriComponentsBuilder.fromCurrentContextPath().path("/api/v1/comments/{id}")
                .buildAndExpand(created.getId()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping("/comments/{id}")
    public CommentDto.CommentDetailDto get(@PathVariable Long id) {
        return comments.detail(id);
    }

    @PatchMapping({"/comment/{id}/edit", "/comments/{id}"})
    public CommentDto.CommentResponse edit(@PathVariable Long id, @AuthenticationPrincipal String loginId,
            @RequestBody CommentDto.CommentRequest request) throws CannotFoundUser {
        return comments.edit(id, request, loginId);
    }

    @DeleteMapping("/comment/{id}/delete")
    public ResponseEntity<Void> deleteLegacy(@PathVariable Long id, @AuthenticationPrincipal String loginId)
            throws CannotFoundUser {
        comments.delete(id, loginId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/comments/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, @AuthenticationPrincipal String loginId)
            throws CannotFoundUser {
        comments.delete(id, loginId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/comment/{id}/{type}")
    public List<CommentDto.CommentDetailDto> list(@PathVariable Long id, @PathVariable String type)
            throws CannotFoundPatchNote, CannotFoundGuide {
        return comments.list(id, type);
    }

    @GetMapping("/guides/{id}/comments")
    public List<CommentDto.CommentDetailDto> listGuide(@PathVariable Long id)
            throws CannotFoundPatchNote, CannotFoundGuide {
        return comments.list(id, "guide");
    }

    @GetMapping("/patch-notes/{id}/comments")
    public List<CommentDto.CommentDetailDto> listPatchNote(@PathVariable Long id)
            throws CannotFoundPatchNote, CannotFoundGuide {
        return comments.list(id, "patchNote");
    }

}
