package com.arcane.Arcane.common.Auth.jwt;

import com.arcane.Arcane.web.User.repository.UserRepository;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.Date;
import java.util.List;
import java.util.Objects;

@Component
@RequiredArgsConstructor
public class JwtAuthorization {
    private final UserRepository users;

    public Authentication authenticate(Claims claims) {
        var user = requireCurrent(claims);
        var authentication = new UsernamePasswordAuthenticationToken(user.getLoginId(), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
        authentication.setDetails(claims);
        return authentication;
    }

    public void requireCurrent(Authentication authentication) {
        if (!(authentication.getDetails() instanceof Claims claims)) {
            throw invalidToken();
        }
        requireCurrent(claims);
    }

    private com.arcane.Arcane.web.User.domain.User requireCurrent(Claims claims) {
        String loginId = claims.get("loginId", String.class);
        if (loginId == null || loginId.isBlank() || claims.getExpiration() == null
                || !claims.getExpiration().after(new Date())) {
            throw invalidToken();
        }
        var user = users.findByLoginId(loginId).orElseThrow(JwtAuthorization::invalidToken);
        String subject = claims.getSubject();
        if ((subject != null && !user.getId().toString().equals(subject))
                || !user.getRole().name().equals(claims.get("role", String.class))
                || !Objects.equals(user.getAuthVersion(), claims.get("authVersion", String.class))) {
            throw invalidToken();
        }
        return user;
    }

    private static BadCredentialsException invalidToken() {
        return new BadCredentialsException("인증 정보가 만료되었거나 유효하지 않습니다.");
    }
}
