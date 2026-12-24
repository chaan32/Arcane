package com.arcane.Arcane.web.PatchNote.service;

import com.arcane.Arcane.common.Exception.Normal.CannotFoundPatchNote;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundUser;
import com.arcane.Arcane.web.PatchNote.domain.PatchNote;
import com.arcane.Arcane.web.PatchNote.dto.PatchNoteDto;
import com.arcane.Arcane.web.PatchNote.repository.PatchNoteRepository;
import com.arcane.Arcane.web.User.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class PatchNoteService {
    private final PatchNoteRepository notes;
    private final UserRepository users;

    public PatchNoteDto.PatchNoteUploadResponseDto create(PatchNoteDto.PatchNoteRequest request, String loginId)
            throws CannotFoundUser {
        var author = users.findByLoginId(loginId)
                .orElseThrow(() -> new CannotFoundUser("해당 관리자 정보를 찾을 수 없습니다."));
        return new PatchNoteDto.PatchNoteUploadResponseDto(notes.save(PatchNote.of(request.getTitle(), request.getContent(), author)));
    }

    public PatchNoteDto.PatchNoteResponseDto detail(Long id) throws CannotFoundPatchNote {
        if (notes.incrementViews(id) == 0) {
            throw notFound();
        }
        return new PatchNoteDto.PatchNoteResponseDto(find(id));
    }

    @Transactional(readOnly = true)
    public List<PatchNoteDto.PatchNoteListResponseDto> list() {
        return notes.findAll().stream().map(PatchNoteDto.PatchNoteListResponseDto::new).toList();
    }

    public PatchNoteDto.PatchNoteResponseDto edit(Long id, PatchNoteDto.PatchNoteRequest request) throws CannotFoundPatchNote {
        PatchNote note = find(id);
        note.update(request.getTitle(), request.getContent());
        notes.flush();
        return new PatchNoteDto.PatchNoteResponseDto(note);
    }

    public void delete(Long id) throws CannotFoundPatchNote {
        notes.delete(find(id));
    }

    public void react(Long id, boolean like) throws CannotFoundPatchNote {
        int changed = like ? notes.incrementLikes(id) : notes.incrementDislikes(id);
        if (changed == 0) {
            throw notFound();
        }
    }

    private PatchNote find(Long id) throws CannotFoundPatchNote {
        return notes.findById(id).orElseThrow(this::notFound);
    }

    private CannotFoundPatchNote notFound() {
        return new CannotFoundPatchNote("해당 패치노트를 찾을 수 없습니다.");
    }
}
