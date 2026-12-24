package com.arcane.Arcane.web.PatchNote.controller;

import com.arcane.Arcane.common.Exception.Normal.CannotFoundPatchNote;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundUser;
import com.arcane.Arcane.web.PatchNote.dto.PatchNoteDto;
import com.arcane.Arcane.web.PatchNote.service.PatchNoteService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
public class PatchNoteController {
    private final PatchNoteService notes;

    @PostMapping("/patchnote/upload")
    @PreAuthorize("hasRole('ADMIN')")
    public PatchNoteDto.PatchNoteUploadResponseDto create(@RequestBody PatchNoteDto.PatchNoteRequest request,
            @AuthenticationPrincipal String loginId) throws CannotFoundUser {
        return notes.create(request, loginId);
    }

    @PostMapping("/patch-notes")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<PatchNoteDto.PatchNoteUploadResponseDto> createNote(
            @Valid @RequestBody PatchNoteDto.PatchNoteRequest request, @AuthenticationPrincipal String loginId)
            throws CannotFoundUser {
        var created = notes.create(request, loginId);
        var location = ServletUriComponentsBuilder.fromCurrentContextPath().path("/api/v1/patch-notes/{id}")
                .buildAndExpand(created.getId()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping({"/patchnote/find/{id}", "/patch-notes/{id}"})
    public PatchNoteDto.PatchNoteResponseDto detail(@PathVariable Long id) throws CannotFoundPatchNote {
        return notes.detail(id);
    }

    @GetMapping({"/patchnote/find/all", "/patch-notes"})
    public List<PatchNoteDto.PatchNoteListResponseDto> list() {
        return notes.list();
    }

    @PatchMapping({"/patchnote/edit/{id}", "/patch-notes/{id}"})
    @PreAuthorize("hasRole('ADMIN')")
    public PatchNoteDto.PatchNoteResponseDto edit(@PathVariable Long id, @RequestBody PatchNoteDto.PatchNoteRequest request)
            throws CannotFoundPatchNote {
        return notes.edit(id, request);
    }

    @DeleteMapping("/patchnote/delete/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> delete(@PathVariable Long id) throws CannotFoundPatchNote {
        notes.delete(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/patch-notes/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> deleteNote(@PathVariable Long id) throws CannotFoundPatchNote {
        notes.delete(id);
        return ResponseEntity.noContent().build();
    }

}
