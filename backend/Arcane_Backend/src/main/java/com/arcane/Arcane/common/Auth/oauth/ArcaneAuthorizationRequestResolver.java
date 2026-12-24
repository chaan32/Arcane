package com.arcane.Arcane.common.Auth.oauth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Component;

@Component
public class ArcaneAuthorizationRequestResolver implements OAuth2AuthorizationRequestResolver {
    private final DefaultOAuth2AuthorizationRequestResolver delegate;
    private final OAuthHandoff handoff;

    public ArcaneAuthorizationRequestResolver(ClientRegistrationRepository registrations, OAuthHandoff handoff) {
        this.delegate = new DefaultOAuth2AuthorizationRequestResolver(registrations, "/oauth2/authorization");
        this.handoff = handoff;
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
        return handoff.bindChallenge(request, delegate.resolve(request));
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String clientRegistrationId) {
        return handoff.bindChallenge(request, delegate.resolve(request, clientRegistrationId));
    }
}
