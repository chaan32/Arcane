package com.arcane.Arcane.web.Comment.service;

import com.arcane.Arcane.common.Exception.Fail.DeleteFail;
import com.arcane.Arcane.common.Exception.Fail.EditFail;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundComment;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundGuide;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundPatchNote;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundUser;
import com.arcane.Arcane.web.Comment.domain.Comment;
import com.arcane.Arcane.web.Comment.dto.CommentDto;
import com.arcane.Arcane.web.Comment.repository.CommentRepository;
import com.arcane.Arcane.web.Guide.domain.Guide;
import com.arcane.Arcane.web.Guide.repository.GuideRepository;
import com.arcane.Arcane.web.PatchNote.domain.PatchNote;
import com.arcane.Arcane.web.PatchNote.repository.PatchNoteRepository;
import com.arcane.Arcane.web.User.domain.User;
import com.arcane.Arcane.web.User.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional
@RequiredArgsConstructor
public class CommentService {
    private final CommentRepository comments;
    private final GuideRepository guides;
    private final PatchNoteRepository patchNotes;
    private final UserRepository users;

    public CommentDto.CommentResponse writeGuide(Long guideId, CommentDto.CommentRequest request, String loginId)
            throws CannotFoundGuide, CannotFoundUser {
        User author = author(loginId);
        return CommentDto.CommentResponse.of(comments.save(new Comment(request.getContent(), author, guide(guideId))), author);
    }

    public CommentDto.CommentResponse writePatchNote(Long noteId, CommentDto.CommentRequest request, String loginId)
            throws CannotFoundPatchNote, CannotFoundUser {
        User author = author(loginId);
        return CommentDto.CommentResponse.of(comments.save(new Comment(request.getContent(), author, note(noteId))), author);
    }

    public CommentDto.CommentResponse edit(Long id, CommentDto.CommentRequest request, String loginId) throws CannotFoundUser {
        User author = author(loginId);
        Comment comment = find(id);
        if (!comment.getAuthor().getId().equals(author.getId())) {
            throw new EditFail("댓글 수정은 작성자만 가능합니다.");
        }
        comment.update(request.getContent());
        return CommentDto.CommentResponse.of(comment, author);
    }

    public void delete(Long id, String loginId) throws CannotFoundUser {
        User author = author(loginId);
        Comment comment = find(id);
        if (!comment.getAuthor().getId().equals(author.getId())) {
            throw new DeleteFail("댓글 삭제는 작성자만 가능합니다.");
        }
        comments.delete(comment);
    }

    public void react(Long id, boolean like) {
        int changed = like ? comments.incrementLikes(id) : comments.incrementDislikes(id);
        if (changed == 0) {
            throw new CannotFoundComment("해당 댓글을 찾을 수 없습니다.");
        }
    }

    @Transactional(readOnly = true)
    public CommentDto.CommentDetailDto detail(Long id) {
        Comment comment = find(id);
        return CommentDto.CommentDetailDto.of(comment, comment.getAuthor());
    }

    @Transactional(readOnly = true)
    public List<CommentDto.CommentDetailDto> list(Long id, String type)
            throws CannotFoundGuide, CannotFoundPatchNote {
        List<Comment> rows = switch (type) {
            case "guide" -> comments.findByGuide(guide(id));
            case "patchNote" -> comments.findByPatchNote(note(id));
            default -> List.of();
        };
        return rows.stream().map(row -> CommentDto.CommentDetailDto.of(row, row.getAuthor())).toList();
    }

    private User author(String loginId) throws CannotFoundUser {
        return users.findByLoginId(loginId)
                .orElseThrow(() -> new CannotFoundUser("해당 유저 정보를 찾을 수 없습니다."));
    }

    private Comment find(Long id) {
        return comments.findById(id)
                .orElseThrow(() -> new CannotFoundComment("해당 댓글을 찾을 수 없습니다."));
    }

    private Guide guide(Long id) throws CannotFoundGuide {
        return guides.findById(id).orElseThrow(() -> new CannotFoundGuide("해당 공략을 찾을 수 없습니다."));
    }

    private PatchNote note(Long id) throws CannotFoundPatchNote {
        return patchNotes.findById(id).orElseThrow(() -> new CannotFoundPatchNote("해당 패치노트를 찾을 수 없습니다."));
    }
}
