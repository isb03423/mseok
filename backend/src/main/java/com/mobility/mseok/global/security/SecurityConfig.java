package com.mobility.mseok.global.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.mobility.mseok.domain.auth.controller.BrowserSessionController;

import jakarta.servlet.DispatcherType;

/**
 * JWT 기반 무상태 인증 설정(BE-16).
 *
 * <p>
 * 별도 JWT 필터를 직접 만들지 않고 Spring Security OAuth2 Resource Server를 사용한다.
 * Authorization: Bearer 헤더의 토큰을 JwtDecoder로 검증하고, role 클레임을 ROLE_ 권한으로 바꿔 SecurityContext에 넣는다.
 * Controller에서는 @AuthenticationPrincipal Jwt로 사용자 ID(subject)를 받는다.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfig {

    private static final String[] PUBLIC_PATHS = {
            "/api/auth/admin/password-reset/identity/requests",
            "/api/auth/admin/password-reset/identity/verify",
            "/api/auth/admin/password-reset/confirm",
            "/api/auth/driver/identity/requests",
            "/api/auth/livestock/identity/requests",
            "/docs",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/error"
    };

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityExceptionHandler securityExceptionHandler,
            @Value("${app.field.service-key:}") String serviceKey,
            @Value("${app.gps.api-key:}") String gpsApiKey)
            throws Exception {
        http
                // 업무 API는 Bearer 인증이다. 브라우저 쿠키 API는 SameSite와 전용 요청 헤더를 검사한다.
                .csrf(AbstractHttpConfigurer::disable)
                // 아래 corsConfigurationSource Bean을 사용한다.
                .cors(Customizer.withDefaults())
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .requestMatchers(HttpMethod.POST,
                                BrowserSessionController.BASE_PATH + "/*/admin-login",
                                BrowserSessionController.BASE_PATH + "/*/driver-verify",
                                BrowserSessionController.BASE_PATH + "/*/livestock-verify",
                                BrowserSessionController.BASE_PATH + "/*/refresh",
                                BrowserSessionController.BASE_PATH + "/*/logout")
                        .permitAll()
                        // GPS 전용 경로를 공통 내부 경로보다 먼저 검사하고 서로 다른 키만 허용한다.
                        .requestMatchers("/internal/gps-tracks", "/internal/gps-tracks/**")
                        .access((authentication, context) -> new AuthorizationDecision(
                                !serviceKeyMatches(serviceKey, gpsApiKey)
                                        && serviceKeyMatches(gpsApiKey,
                                                context.getRequest().getHeader("X-GPS-API-Key"))))
                        .requestMatchers("/internal/**").access((authentication, context) -> new AuthorizationDecision(
                                serviceKeyMatches(serviceKey, context.getRequest().getHeader("X-Service-Key"))))
                        .anyRequest().authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(securityExceptionHandler)
                        .accessDeniedHandler(securityExceptionHandler))
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(securityExceptionHandler)
                        .accessDeniedHandler(securityExceptionHandler));
        return http.build();
    }

    @Bean
    public JwtEncoder jwtEncoder(JwtProperties jwtProperties) {
        return NimbusJwtEncoder.withSecretKey(jwtProperties.secretKey()).algorithm(MacAlgorithm.HS256).build();
    }

    /** API 요청 인증용. Access 토큰만 통과시킨다. */
    @Bean
    public JwtDecoder jwtDecoder(JwtProperties jwtProperties) {
        return JwtTokenProvider.createDecoder(jwtProperties.secretKey(), JwtTokenProvider.ACCESS_TOKEN_TYPE);
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins}") List<String> allowedOrigins) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(allowedOrigins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Last-Event-ID"));
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        // 별도 출처에 배포하는 경우에도 브라우저 세션 경로에서만 쿠키 전송을 허용한다.
        CorsConfiguration browserSession = new CorsConfiguration(configuration);
        browserSession.addAllowedHeader("X-Mseok-Browser");
        browserSession.setAllowCredentials(true);
        source.registerCorsConfiguration(BrowserSessionController.BASE_PATH + "/**", browserSession);
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

    private static boolean serviceKeyMatches(String expected, String provided) {
        return !expected.isBlank() && provided != null && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8));
    }

    private JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authoritiesConverter = new JwtGrantedAuthoritiesConverter();
        authoritiesConverter.setAuthoritiesClaimName(JwtTokenProvider.ROLE_CLAIM);
        authoritiesConverter.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authoritiesConverter);
        return converter;
    }
}
