package com.arcane.Arcane.common.Auth;

import com.arcane.Arcane.common.Auth.jwt.JwtAuthenticationFilter;
import com.arcane.Arcane.common.Auth.oauth.ArcaneAuthorizationRequestResolver;
import com.arcane.Arcane.common.Auth.oauth.CustomOAuth2UserService;
import com.arcane.Arcane.common.Auth.oauth.OAuth2FailureHandler;
import com.arcane.Arcane.common.Auth.oauth.OAuth2SuccessHandler;
import com.arcane.Arcane.common.Exception.Handler.PatchNoteAccessDenieHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.autoconfigure.security.servlet.EndpointRequest;
import org.springframework.boot.actuate.autoconfigure.web.server.ManagementPortType;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import com.arcane.Arcane.common.Exception.Handler.ApiProblems;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;


import java.util.Arrays;
import java.util.List;


@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
@EnableMethodSecurity
public class SecurityConfig {
    private final PatchNoteAccessDenieHandler patchNoteAccessDenieHandler;

    @Value("${app.cors.allowed-origin-patterns:http://localhost:3000,http://127.0.0.1:3000}")
    private String allowedOriginPatterns;

    @Value("${arcane.swagger.enabled:false}")
    private boolean swaggerEnabled;

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtAuthenticationFilter,
            CustomOAuth2UserService customOAuth2UserService,
            ArcaneAuthorizationRequestResolver authorizationResolver,
            OAuth2SuccessHandler oAuth2SuccessHandler,
            OAuth2FailureHandler oAuth2FailureHandler,
            org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient<org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest> oauthTokenResponseClient,
            ObjectMapper objectMapper,
            Environment environment
    ) throws Exception {
        RequestMatcher loopback = new OrRequestMatcher(
                new IpAddressMatcher("127.0.0.0/8"), new IpAddressMatcher("::1"));
        RequestMatcher internalPrometheus = ManagementPortType.get(environment) == ManagementPortType.DIFFERENT
                ? EndpointRequest.to("prometheus")
                : request -> false;

        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(csrf -> csrf.disable())
                // OAuth2 로그인은 provider로 이동했다가 다시 돌아오는 동안 state 값을 검증해야 한다.
                // 그래서 OAuth2 콜백 구간에서는 세션이 필요하지만, API 인증 자체는 기존처럼 JWT 필터가 처리한다.
                .sessionManagement(sess -> sess.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(
                        (request, response, error) -> {
                            response.setStatus(401);
                            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                            objectMapper.writeValue(response.getOutputStream(),
                                    ApiProblems.of(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."));
                        }, new OrRequestMatcher(
                                AntPathRequestMatcher.antMatcher("/api/v1/**"),
                                AntPathRequestMatcher.antMatcher("/import/**"),
                                AntPathRequestMatcher.antMatcher("/actuator/**"),
                                AntPathRequestMatcher.antMatcher("/swagger-ui.html"),
                                AntPathRequestMatcher.antMatcher("/swagger-ui/**"),
                                AntPathRequestMatcher.antMatcher("/v3/api-docs/**"),
                                AntPathRequestMatcher.antMatcher("/v3/api-docs.yaml"))))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers(internalPrometheus).permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**", "/v3/api-docs.yaml")
                        .access((authentication, context) -> new AuthorizationDecision(
                                swaggerEnabled && loopback.matches(context.getRequest())))
                        .requestMatchers(
                                "/actuator/**",
                                "/api/v1/admin/**",
                                "/import/**",
                                "/api/v1/tune/**",
                                "/api/v1/modeling/score/benchmark",
                                "/api/v1/summoner/search/benchmark",
                                "/api/v1/summoner/search/elasticsearch/reindex",
                                "/api/v1/patchnote/riot/cache"
                        ).hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/reactions/visitor",
                                "/api/v1/guides/*/reactions", "/api/v1/patch-notes/*/reactions",
                                "/api/v1/comments/*/reactions").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/guides", "/api/v1/guides/**", "/api/v1/comments/**",
                                "/api/v1/patch-notes", "/api/v1/patch-notes/**", "/api/v1/game-data/patch-version").permitAll()
                        .requestMatchers("/api/v1/user/me", "/api/v1/user/me/**", "/api/v1/user/onboarding",
                                "/api/v1/user/oauth/link-intent/**").authenticated()
                        .requestMatchers(AntPathRequestMatcher.antMatcher("/ws/**")).permitAll()
                        .requestMatchers(
                                "/oauth2/**",
                                "/login/oauth2/**",
                                "/api/v1/user/**",
                                "/api/v1/summoner/**",
                                "/api/v1/patchnote/test", "/api/v1/patchnote/find/*", "/api/v1/patchnote/edit/*", "/api/v1/patchnote/delete/*", "/api/v1/patchnote/show/**", "/api/v1/patchnote/riot/**",
                                "/api/v1/comment/**",
                                "/api/v1/champion/**",
                                "/api/v1/rune/**",
                                "/api/v1/summoner-spell",
                                "/api/v1/summoner-spell/*",
                                "/api/v1/strategy/**",
                                "/api/v1/statistics/**",
                                "/api/v1/analysis/**",
                                "/api/v1/modeling/**",
                                "/api/v1/ranker/**",
                                "/api/v1/ranker/store-rankers/**",
                                "/api/v1/championDetail/*",
                                "/api/v1/ranker/automatic/test",
                                "/api/v1/additionalData/iconAndLevel",
                                "/tune.html",
                                "/static/**",
                                "/favicon.ico",
                                "/api/waiting",
                                "/api/waiting/**"
                        ).permitAll()
                        .anyRequest().authenticated()
//
                )
                .oauth2Login(oauth -> oauth
                        .tokenEndpoint(endpoint -> endpoint.accessTokenResponseClient(oauthTokenResponseClient))
                        .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(authorizationResolver))
                        // Google/Naver에서 받은 사용자 정보를 users 테이블에 저장하거나 갱신한다.
                        .userInfoEndpoint(userInfo -> userInfo.userService(customOAuth2UserService))
                        // 저장된 User 기준으로 JWT를 발급하고 프론트 콜백 URL로 리다이렉트한다.
                        .successHandler(oAuth2SuccessHandler)
                        // OAuth 로그인 실패 시에도 프론트가 처리할 수 있게 콜백 URL로 돌려보낸다.
                        .failureHandler(oAuth2FailureHandler)
                )
                .exceptionHandling(exception -> exception.accessDeniedHandler(patchNoteAccessDenieHandler)) // patchnote 접근 권한 오류 핸들러
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    // CORS 설정
    @Bean
    public CorsConfigurationSource corsConfigurationSource(){
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(parseAllowedOriginPatterns());
        config.setAllowedMethods(List.of("GET","POST","PUT","DELETE","PATCH","OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config); // 모든 경로에 대해 위 설정 적용
        return source;
    }
    @Bean
    public WebSecurityCustomizer webSecurityCustomizer() {
        return (web) -> web.ignoring()
                .requestMatchers("/tune.html", "/favicon.ico", "/static/**");
    }

    private List<String> parseAllowedOriginPatterns() {
        return Arrays.stream(allowedOriginPatterns.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isBlank())
                .toList();
    }
}
