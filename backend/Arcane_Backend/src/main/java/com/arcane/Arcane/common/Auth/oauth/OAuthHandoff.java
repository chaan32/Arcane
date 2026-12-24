package com.arcane.Arcane.common.Auth.oauth;

import com.arcane.Arcane.common.Auth.jwt.JwtUtil;
import com.arcane.Arcane.web.User.domain.OAuthProvider;
import com.arcane.Arcane.web.User.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Objects;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class OAuthHandoff {
    private static final String CHALLENGE = OAuthHandoff.class.getName() + ".challenge";
    private static final String STATE = OAuthHandoff.class.getName() + ".state";
    private static final Pattern BASE64_URL = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final String REDIS_PREFIX = "arcane:oauth:handoff:";

    private final StringRedisTemplate redis;
    private final UserRepository users;
    private final JwtUtil jwt;
    private final SecureRandom random = new SecureRandom();

    public OAuth2AuthorizationRequest bindChallenge(HttpServletRequest request, OAuth2AuthorizationRequest authorization) {
        if (authorization == null || !validValue(request.getParameter("arcane_challenge"))) {
            return null;
        }
        HttpSession session = request.getSession();
        session.setAttribute(CHALLENGE, request.getParameter("arcane_challenge"));
        session.setAttribute(STATE, authorization.getState());
        return authorization;
    }

    public String issue(HttpServletRequest request, ArcaneOAuth2User principal) {
        HttpSession session = request.getSession(false);
        if (session == null || !Objects.equals(session.getAttribute(STATE), request.getParameter("state"))
                || !(session.getAttribute(CHALLENGE) instanceof String challenge)) {
            throw invalidCode();
        }

        byte[] entropy = new byte[32];
        random.nextBytes(entropy);
        String code = encode(entropy);
        String value = challenge + "|" + principal.getUser().getId() + "|" + principal.getProvider().name();
        redis.opsForValue().set(REDIS_PREFIX + code, value, Duration.ofMinutes(2));
        return code;
    }

    public ExchangeResponse exchange(String code, String verifier) {
        if (!validValue(code) || !validValue(verifier)) {
            throw invalidCode();
        }
        String key = REDIS_PREFIX + code;
        String value = redis.opsForValue().get(key);
        if (value == null || !matchesChallenge(value, verifier) || !value.equals(redis.opsForValue().getAndDelete(key))) {
            throw invalidCode();
        }

        String[] parts = value.split("\\|");
        var user = users.findById(Long.parseLong(parts[1])).orElseThrow(OAuthHandoff::invalidCode);
        return new ExchangeResponse(jwt.createToken(user), user.getId(), user.getLoginId(),
                user.getNickName(), user.getRole().name(), OAuthProvider.valueOf(parts[2]).name().toLowerCase(java.util.Locale.ROOT),
                user.isOnboardingRequired());
    }

    private static boolean validValue(String value) {
        return value != null && BASE64_URL.matcher(value).matches();
    }

    private static boolean matchesChallenge(String value, String verifier) {
        try {
            byte[] proof = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return MessageDigest.isEqual(encode(proof).getBytes(StandardCharsets.US_ASCII),
                    value.substring(0, value.indexOf('|')).getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static ResponseStatusException invalidCode() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "소셜 로그인 요청이 만료되었거나 유효하지 않습니다.");
    }

    public record ExchangeResponse(String token, Long userId, String loginId, String nickName,
                                   String role, String provider, boolean needsOnboarding) {}
}
