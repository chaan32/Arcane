package com.arcane.Arcane.common.Auth.oauth;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;

@Component
@RequiredArgsConstructor
public class OAuth2SuccessHandler implements AuthenticationSuccessHandler {
    private final OAuthHandoff handoff;
    private final OAuth2FailureHandler failureHandler;

    @Value("${app.oauth2.redirect-uri:http://localhost:3000/oauth/callback}")
    private String frontendRedirectUri;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication) throws IOException, ServletException {
        String code;
        try {
            code = handoff.issue(request, (ArcaneOAuth2User) authentication.getPrincipal());
        } catch (RuntimeException failure) {
            failureHandler.onAuthenticationFailure(request, response,
                    new org.springframework.security.authentication.AuthenticationServiceException("OAuth handoff failed.", failure));
            return;
        } finally {
            SecurityContextHolder.clearContext();
            var session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
        }

        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        String redirectUrl = UriComponentsBuilder.fromUriString(frontendRedirectUri)
                .fragment("code=" + code).build().toUriString();
        response.sendRedirect(redirectUrl);
    }
}
