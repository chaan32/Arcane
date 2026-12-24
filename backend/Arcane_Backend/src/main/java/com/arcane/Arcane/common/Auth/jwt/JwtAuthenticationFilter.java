package com.arcane.Arcane.common.Auth.jwt;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;


@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtUtil jwtUtil;
    private final JwtAuthorization authorization;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {

        String header = request.getHeader("Authorization");

        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7); // 7자리 끊고

            try {
                SecurityContextHolder.getContext().setAuthentication(authorization.authenticate(jwtUtil.parseClaims(token)));
            } catch (ExpiredJwtException e) {
                SecurityContextHolder.clearContext();
                writeUnauthorizedResponse(response, "TOKEN_EXPIRED", "로그인 시간이 만료되었습니다. 다시 로그인해주세요.");
                return;
            } catch (JwtException | IllegalArgumentException | BadCredentialsException e) {
                SecurityContextHolder.clearContext();
                writeUnauthorizedResponse(response, "INVALID_TOKEN", "유효하지 않은 인증 토큰입니다. 다시 로그인해주세요.");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private void writeUnauthorizedResponse(
            HttpServletResponse response,
            String code,
            String message
    ) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("""
                {"code":"%s","message":"%s"}
                """.formatted(code, message));
    }
}
