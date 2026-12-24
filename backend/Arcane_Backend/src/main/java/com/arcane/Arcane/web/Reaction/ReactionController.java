package com.arcane.Arcane.web.Reaction;

import com.arcane.Arcane.common.Exception.Normal.CannotFoundPatchNote;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import java.security.Principal;
import org.springframework.web.bind.annotation.*;

import com.arcane.Arcane.web.Reaction.ReactionService.Target;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ReactionController {
    private final ReactionService reactions;

    @PostMapping("/reactions/visitor")
    public ResponseEntity<VisitorToken> issueVisitorToken() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new VisitorToken(reactions.issueGuestToken()));
    }

    @PostMapping("/{resource:guides|patch-notes|comments}/{id}/reactions")
    public ReactionResponse submit(@PathVariable String resource, @PathVariable long id, @RequestBody ReactionRequest request,
            Principal principal, @RequestHeader(name = "X-Reaction-Token", required = false) String token) throws CannotFoundPatchNote {
        Target target = switch (resource) {
            case "guides" -> Target.GUIDE;
            case "patch-notes" -> Target.PATCH_NOTE;
            default -> Target.COMMENT;
        };
        if (request == null || request.type() == null) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "반응 종류가 필요합니다.");
        }
        return react(target, id, request.type() == Type.LIKE, principal, token);
    }

    @PostMapping("/strategy/detail/{id}/{reaction:likes|dislikes}")
    public ReactionResponse guide(@PathVariable long id, @PathVariable String reaction,
            Principal principal, @RequestHeader(name = "X-Reaction-Token", required = false) String token)
            throws CannotFoundPatchNote {
        return react(Target.GUIDE, id, "likes".equals(reaction), principal, token);
    }

    @PostMapping("/patchnote/show/{id}/{reaction:likes|dislikes}")
    public ReactionResponse note(@PathVariable long id, @PathVariable String reaction,
            Principal principal, @RequestHeader(name = "X-Reaction-Token", required = false) String token)
            throws CannotFoundPatchNote {
        return react(Target.PATCH_NOTE, id, "likes".equals(reaction), principal, token);
    }

    @PostMapping("/comment/show/{id}/{reaction:likes|dislikes}")
    public ReactionResponse comment(@PathVariable long id, @PathVariable String reaction,
            Principal principal, @RequestHeader(name = "X-Reaction-Token", required = false) String token)
            throws CannotFoundPatchNote {
        return react(Target.COMMENT, id, "likes".equals(reaction), principal, token);
    }

    private ReactionResponse react(Target target, long id, boolean like, Principal principal, String token)
            throws CannotFoundPatchNote {
        reactions.react(target, id, like, principal == null ? null : principal.getName(), token);
        return new ReactionResponse("반응을 남겼습니다.");
    }

    public enum Type { LIKE, DISLIKE }
    public record ReactionRequest(Type type) {}
    public record ReactionResponse(String message) {}
    public record VisitorToken(String token) {}
}
