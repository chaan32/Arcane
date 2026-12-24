package com.arcane.Arcane.web.Reaction;

import com.arcane.Arcane.common.Exception.Normal.CannotFoundPatchNote;
import com.arcane.Arcane.web.Comment.service.CommentService;
import com.arcane.Arcane.web.Guide.service.GuideService;
import com.arcane.Arcane.web.PatchNote.service.PatchNoteService;
import com.arcane.Arcane.web.User.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ReactionService {
    private static final String GUEST_KEY_PREFIX = "arcane:reaction:visitor:";
    private static final Duration GUEST_LIFETIME = Duration.ofDays(365);
    private final StringRedisTemplate redis;
    private final ReactionDao claims;
    private final UserRepository users;
    private final GuideService guides;
    private final PatchNoteService notes;
    private final CommentService comments;

    public String issueGuestToken() {
        String token = UUID.randomUUID().toString();
        redis.opsForValue().set(GUEST_KEY_PREFIX + token, "1", GUEST_LIFETIME);
        return token;
    }

    @Transactional(rollbackFor = Exception.class)
    public void react(Target target, long id, boolean like, String loginId, String guestToken)
            throws CannotFoundPatchNote {
        String actor = actor(loginId, guestToken);
        if (!claims.claim(target.name() + ":" + id + ":" + actor)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이 글에는 이미 반응을 남겼습니다.");
        }
        switch (target) {
            case GUIDE -> guides.react(id, like);
            case PATCH_NOTE -> notes.react(id, like);
            case COMMENT -> comments.react(id, like);
        }
    }

    private String actor(String loginId, String guestToken) {
        if (loginId != null) {
            return users.findByLoginId(loginId).map(user -> "user:" + user.getId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."));
        }

        String token;
        try {
            token = guestToken != null && guestToken.length() == 36
                    ? UUID.fromString(guestToken).toString() : null;
        } catch (IllegalArgumentException invalid) {
            token = null;
        }
        if (token == null || !Boolean.TRUE.equals(redis.hasKey(GUEST_KEY_PREFIX + token))) {
            throw new ResponseStatusException(HttpStatus.PRECONDITION_REQUIRED, "반응 토큰을 다시 발급해 주세요.");
        }
        return "guest:" + token;
    }

    public enum Target { GUIDE, PATCH_NOTE, COMMENT }
}
