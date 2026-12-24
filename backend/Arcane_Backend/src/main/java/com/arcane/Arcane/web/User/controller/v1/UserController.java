package com.arcane.Arcane.web.User.controller.v1;

import com.arcane.Arcane.common.Auth.oauth.CustomOAuth2UserService;
import com.arcane.Arcane.common.Auth.oauth.OAuthHandoff;
import com.arcane.Arcane.common.Exception.RiotAPI.CannotFoundSummoner;
import com.arcane.Arcane.common.Exception.RiotAPI.IsPresentLoginId;
import com.arcane.Arcane.web.User.domain.OAuthProvider;
import com.arcane.Arcane.web.User.dto.request.OAuthOnboardingRequestDto;
import com.arcane.Arcane.web.User.dto.request.UserCheckGameNameRequestDto;
import com.arcane.Arcane.web.User.dto.request.UserLoginRequestDto;
import com.arcane.Arcane.web.User.dto.request.UserSignUpRequestDto;
import com.arcane.Arcane.web.User.dto.response.UserResponses;
import com.arcane.Arcane.web.User.service.UserService;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import com.arcane.Arcane.common.Auth.LoginAttemptLimiter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;

@RestController
@RequestMapping("/api/v1/user")
@RequiredArgsConstructor
public class UserController {
    private final UserService users;
    private final OAuthHandoff oauthHandoff;
    private final LoginAttemptLimiter loginAttemptLimiter;

    @PostMapping("/oauth/exchange")
    public org.springframework.http.ResponseEntity<OAuthHandoff.ExchangeResponse> exchange(@RequestBody OAuthExchange request) {
        return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(oauthHandoff.exchange(request.code(), request.verifier()));
    }

    public record OAuthExchange(String code, String verifier) {}

    @PostMapping("/login")
    public UserResponses.Login login(@RequestBody UserLoginRequestDto request, HttpServletRequest http) {
        loginAttemptLimiter.reserve(request.getLoginId(), http.getRemoteAddr());
        return users.login(request);
    }

    @PostMapping("/check/nickName")
    public UserResponses.NickNameCheck nickNameCheck(@RequestBody UserSignUpRequestDto.NickNameRequestDto request) {
        return new UserResponses.NickNameCheck(users.checkPossibleUsingNickName(request.getNickName()));
    }

    @PostMapping("/check/loginId")
    public UserResponses.LoginIdCheck loginIdCheck(@RequestBody UserSignUpRequestDto.LoginIdRequestDto request) {
        return new UserResponses.LoginIdCheck(users.loginIdCheckV1(request.getLoginId()));
    }

    @PostMapping("/check/gameName")
    public UserResponses.GameNameCheck gameNameCheck(@RequestBody UserCheckGameNameRequestDto request)
            throws CannotFoundSummoner {
        var account = users.gameNameCheck(request.getGameName(), request.getTagLine());
        return account == null ? new UserResponses.GameNameCheck(null, "false", null, null, null)
                : new UserResponses.GameNameCheck("true", null, account.getPuuid(), request.getGameName(), request.getTagLine());
    }

    @PostMapping("/signup")
    public UserResponses.Signup signup(@Valid @RequestBody UserSignUpRequestDto request)
            throws IsPresentLoginId, CannotFoundSummoner {
        users.enroll(request);
        return new UserResponses.Signup("success");
    }

    @PostMapping("/onboarding")
    public UserResponses.Onboarding onboard(@AuthenticationPrincipal String loginId,
                                            @RequestBody OAuthOnboardingRequestDto request) {
        requireLogin(loginId);
        try {
            return UserResponses.Onboarding.from(users.completeOAuthOnboarding(loginId, request.getNickName()));
        } catch (IllegalArgumentException problem) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, problem.getMessage(), problem);
        }
    }

    @PostMapping("/me/logout-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logoutAll(@AuthenticationPrincipal String loginId) {
        requireLogin(loginId);
        users.revokeTokens(loginId);
    }

    @GetMapping("/me")
    public UserResponses.Profile me(@AuthenticationPrincipal String loginId) {
        requireLogin(loginId);
        try {
            var user = users.getCurrentUser(loginId);
            var providers = users.getConnectedOAuthProviders(user).stream().map(it -> it.name().toLowerCase(Locale.ROOT)).toList();
            return UserResponses.Profile.from(user, providers);
        } catch (IllegalArgumentException problem) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, problem.getMessage(), problem);
        }
    }

    @PatchMapping("/me/nickname")
    public UserResponses.NickNameUpdate updateName(@AuthenticationPrincipal String loginId,
                                                  @RequestBody OAuthOnboardingRequestDto request) {
        requireLogin(loginId);
        try {
            return UserResponses.NickNameUpdate.from(users.updateNickName(loginId, request.getNickName()));
        } catch (IllegalArgumentException problem) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, problem.getMessage(), problem);
        }
    }

    @PostMapping("/oauth/link-intent/{provider}")
    public UserResponses.OAuthLink link(@AuthenticationPrincipal String loginId, @PathVariable String provider,
                                        HttpSession session) {
        requireLogin(loginId);
        OAuthProvider selected;
        try {
            selected = OAuthProvider.valueOf(provider.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException problem) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "지원하지 않는 소셜 로그인입니다.", problem);
        }
        if (selected == OAuthProvider.LOCAL) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "지원하지 않는 소셜 로그인입니다.");
        }
        session.setAttribute(CustomOAuth2UserService.OAUTH_LINK_LOGIN_ID_SESSION_KEY, loginId);
        session.setAttribute(CustomOAuth2UserService.OAUTH_LINK_PROVIDER_SESSION_KEY, selected.name());
        return new UserResponses.OAuthLink("/oauth2/authorization/" + selected.name().toLowerCase(Locale.ROOT));
    }

    private void requireLogin(String loginId) {
        if (loginId == null || loginId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
        }
    }
}
