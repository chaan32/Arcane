package com.arcane.Arcane.web.User.service;

import com.arcane.Arcane.web.User.dto.request.UserLoginRequestDto;
import com.arcane.Arcane.web.User.dto.request.UserSignUpRequestDto;
import com.arcane.Arcane.common.Auth.jwt.JwtUtil;
import com.arcane.Arcane.common.Exception.Fail.CannotSignUp;
import com.arcane.Arcane.common.Exception.RiotAPI.CannotFoundSummoner;
import com.arcane.Arcane.common.Exception.RiotAPI.IsPresentLoginId;
import com.arcane.Arcane.riot.RiotInform.dto.RiotAccountDto;
import com.arcane.Arcane.riot.RiotInform.service.RiotApiService;
import com.arcane.Arcane.web.User.domain.OAuthAccount;
import com.arcane.Arcane.web.User.domain.OAuthProvider;
import com.arcane.Arcane.web.User.domain.User;
import com.arcane.Arcane.web.User.repository.OAuthAccountRepository;
import com.arcane.Arcane.web.User.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import com.arcane.Arcane.web.User.dto.response.UserResponses;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class UserService {
    private final UserRepository userRepository;
    private final OAuthAccountRepository oAuthAccountRepository;
    private final RiotApiService riotApiService;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    public void enroll(UserSignUpRequestDto request) throws IsPresentLoginId, CannotFoundSummoner {
        String loginId = request.getLoginId().trim();
        String nickname = request.getNickName().trim();
        if (request.getLoginPw().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw new CannotSignUp("비밀번호는 UTF-8 기준 72바이트 이하여야 합니다.");
        }
        if (userRepository.findByLoginId(loginId).isPresent()) {
            throw new IsPresentLoginId("이미 사용 중인 아이디입니다.");
        }
        if (userRepository.findByNickName(nickname).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다.");
        }
        RiotAccountDto account = gameNameCheck(request.getGameName().trim(), request.getTagLine().trim());
        if (account == null || account.getPuuid() == null || account.getPuuid().isBlank()
                || account.getGameName() == null || account.getTagLine() == null) {
            throw new CannotSignUp("라이엇 계정을 확인하지 못했습니다.");
        }
        try {
            userRepository.saveAndFlush(User.localAccount(loginId, passwordEncoder.encode(request.getLoginPw()),
                    nickname, account.getGameName(), account.getTagLine(), account.getPuuid()));
        } catch (org.springframework.dao.DataIntegrityViolationException conflict) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 사용 중인 아이디 또는 닉네임입니다.", conflict);
        }
    }

    public UserResponses.Login login(UserLoginRequestDto dto) {
        User user = userRepository.findByLoginId(dto.getLoginId()).orElse(null);
        if (user == null) {
            throw invalidLogin("아이디 또는 비밀번호가 올바르지 않습니다.");
        }
        if (user.getLoginPw() == null || dto.getLoginPw() == null
                || User.OAUTH_PASSWORD_PLACEHOLDER.equals(user.getLoginPw())
                || !passwordEncoder.matches(dto.getLoginPw(), user.getLoginPw())) {
            throw invalidLogin("아이디 또는 비밀번호가 올바르지 않습니다.");
        }
        return new UserResponses.Login(user.getId(), jwtUtil.createToken(user),
                "Login Success", true, user.getNickName(), user.getRole().name());
    }

    private ResponseStatusException invalidLogin(String message) {
        var failure = new ResponseStatusException(HttpStatus.UNAUTHORIZED, message);
        failure.getBody().setProperty("login", false);
        return failure;
    }

    public Boolean loginIdCheckV1(String loginId){
        log.info("loginIdCheck [V1]: loginId={}", loginId);
        return userRepository.findByLoginId(loginId).isPresent();
    }

    public Boolean loginIdCheckV2(String loginId){
        log.info("loginIdCheck [V2]: loginId={}", loginId);
        boolean present = userRepository.findByLoginId(loginId).isPresent();
        try{
            if (present == false){
                return false;
            }
            else throw new IsPresentLoginId("loginId은 중복된 아이디 입니다. ");
        } catch (IsPresentLoginId e){
            return true;
        }
    }

    public RiotAccountDto gameNameCheck(String gameName, String tagLine) throws CannotFoundSummoner {
        return riotApiService.getSummonerInfo(gameName, tagLine);
    }

    public Optional<User> findByLoginId(String loginId) {
        return userRepository.findByLoginId(loginId);
    }

    @Transactional
    public void revokeTokens(String loginId) {
        getCurrentUser(loginId).revokeTokens();
    }

    @Transactional(readOnly = true)
    public User getCurrentUser(String loginId) {
        if (loginId == null || loginId.isBlank()) {
            throw new IllegalArgumentException("로그인이 필요합니다.");
        }

        return userRepository.findByLoginId(loginId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));
    }

    @Transactional(readOnly = true)
    public List<OAuthProvider> getConnectedOAuthProviders(User user) {
        return oAuthAccountRepository.findAllByUser(user).stream()
                .map(OAuthAccount::getProvider)
                .toList();
    }

    @Transactional
    public User upsertOAuthUser(OAuthProvider provider, String providerId, String email, String nickName, String profileImage) {
        log.info("OAuth login start: provider={}", provider);

        // 1. 이미 연결된 OAuth 계정인지 먼저 확인한다.
        // 예: GOOGLE + google-sub-123 이 oauth_accounts에 있으면 그 row가 가리키는 User가 실제 로그인 유저다.
        Optional<OAuthAccount> savedOAuthAccount = oAuthAccountRepository.findByProviderAndProviderId(provider, providerId);
        if (savedOAuthAccount.isPresent()) {
            OAuthAccount oAuthAccount = savedOAuthAccount.get();
            oAuthAccount.updateProfile(email, profileImage);

            User user = oAuthAccount.getUser();
            user.updateOAuthProfile(email, nickName, profileImage);
            log.info("OAuth account matched: provider={}, userId={}, onboardingRequired={}", provider, user.getId(), user.isOnboardingRequired());
            return user;
        }

        User user = userRepository.save(User.oauth(provider, providerId, email, nickName, profileImage));

        // 4. OAuth 계정 식별 정보는 users가 아니라 oauth_accounts에 저장한다.
        oAuthAccountRepository.save(OAuthAccount.of(user, provider, providerId, email, profileImage));
        log.info("OAuth account linked: provider={}, userId={}, onboardingRequired={}", provider, user.getId(), user.isOnboardingRequired());
        return user;
    }

    @Transactional
    public User linkOAuthAccount(String loginId, OAuthProvider provider, String providerId, String email, String nickName, String profileImage) {
        if (provider == null || provider == OAuthProvider.LOCAL) {
            throw new IllegalArgumentException("연동할 OAuth provider가 올바르지 않습니다.");
        }

        User currentUser = getCurrentUser(loginId);

        Optional<OAuthAccount> savedOAuthAccount = oAuthAccountRepository.findByProviderAndProviderId(provider, providerId);
        if (savedOAuthAccount.isPresent()) {
            OAuthAccount oAuthAccount = savedOAuthAccount.get();
            if (!oAuthAccount.getUser().getId().equals(currentUser.getId())) {
                throw new IllegalStateException("이미 다른 ARCANE 계정에 연결된 소셜 계정입니다.");
            }

            oAuthAccount.updateProfile(email, profileImage);
            currentUser.updateOAuthProfile(email, nickName, profileImage);
            log.info("OAuth link already matched: provider={}, userId={}", provider, currentUser.getId());
            return currentUser;
        }

        oAuthAccountRepository.findByUserAndProvider(currentUser, provider)
                .ifPresent(existingAccount -> {
                    throw new IllegalStateException("이미 같은 provider가 연결되어 있습니다: " + provider);
                });

        currentUser.updateOAuthProfile(email, nickName, profileImage);
        oAuthAccountRepository.save(OAuthAccount.of(currentUser, provider, providerId, email, profileImage));
        log.info("OAuth linked to current user: provider={}, userId={}", provider, currentUser.getId());
        return currentUser;
    }

    public boolean checkPossibleUsingNickName(String nickName) {
        return userRepository.findByNickName(nickName).isPresent();
    }

    @Transactional
    public User completeOAuthOnboarding(String loginId, String nickName) {
        if (loginId == null || loginId.isBlank()) {
            throw new IllegalArgumentException("로그인 정보가 없습니다.");
        }
        if (nickName == null || nickName.isBlank()) {
            throw new IllegalArgumentException("별명을 입력해주세요.");
        }

        String normalizedNickName = nickName.trim();
        if (normalizedNickName.length() < 2 || normalizedNickName.length() > 20) {
            throw new IllegalArgumentException("별명은 2자 이상 20자 이하로 입력해주세요.");
        }

        User user = userRepository.findByLoginId(loginId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        userRepository.findByNickName(normalizedNickName)
                .filter(existingUser -> !existingUser.getId().equals(user.getId()))
                .ifPresent(existingUser -> {
                    throw new IllegalArgumentException("이미 사용 중인 별명입니다.");
                });

        user.completeOnboarding(normalizedNickName);
        return user;
    }

    @Transactional
    public User updateNickName(String loginId, String nickName) {
        return completeOAuthOnboarding(loginId, nickName);
    }
}
