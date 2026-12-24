package com.arcane.Arcane.web.User.dto.response;

import com.arcane.Arcane.web.User.domain.User;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public final class UserResponses {
    private UserResponses() {}

    public record Login(@JsonProperty("user_id") Long userId, String token, String message,
                        boolean login, String nickName, String role) {}

    public record NickNameCheck(boolean isPresentNickName) {}
    public record LoginIdCheck(boolean isPresentId) {}
    public record Signup(String enroll) {}
    public record OAuthLink(String authorizationUrl) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GameNameCheck(String isPresentNickName, String isPresentGameName, String puuid, String gameName, String tagLine) {}

    public record Profile(Long userId, String loginId, String nickName, String email, String profileImage,
                          List<String> connectedProviders, boolean onboardingCompleted, String role) {
        public static Profile from(User user, List<String> providers) {
            return new Profile(user.getId(), user.getLoginId(), user.getNickName(), user.getEmail(),
                    user.getProfileImage(), providers, !user.isOnboardingRequired(), user.getRole().name());
        }
    }

    public record Onboarding(Long userId, String loginId, String nickName, String role, boolean onboardingCompleted) {
        public static Onboarding from(User user) {
            return new Onboarding(user.getId(), user.getLoginId(), user.getNickName(), user.getRole().name(),
                    !user.isOnboardingRequired());
        }
    }

    public record NickNameUpdate(Long userId, String loginId, String nickName, String role) {
        public static NickNameUpdate from(User user) {
            return new NickNameUpdate(user.getId(), user.getLoginId(), user.getNickName(), user.getRole().name());
        }
    }
}
