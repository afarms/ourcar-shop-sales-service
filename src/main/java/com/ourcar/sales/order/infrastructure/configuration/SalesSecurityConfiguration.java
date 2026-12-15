package com.ourcar.sales.order.infrastructure.configuration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;

@Configuration
public class SalesSecurityConfiguration {
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final String ORDERS = "/api/v1/orders";
    private static final String ACCESS_TOKEN = "OURCAR_ACCESS_TOKEN";

    @Bean
    SecurityFilterChain salesSecurity(HttpSecurity http) throws Exception {
        var roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        var authentication = new JwtAuthenticationConverter();
        authentication.setJwtGrantedAuthoritiesConverter(jwt -> {
            var authorities = new ArrayList<>(roles.convert(jwt));
            if ("access".equals(jwt.getClaims().get("token_use"))) {
                authorities.add(new SimpleGrantedAuthority(ACCESS_TOKEN));
            }
            return authorities;
        });

        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers(HttpMethod.POST, ORDERS).access(AuthorizationManagers.allOf(
                                AuthorityAuthorizationManager.hasRole("CUSTOMER"), AuthorityAuthorizationManager.hasAuthority(ACCESS_TOKEN)))
                        .requestMatchers(HttpMethod.PATCH, ORDERS + "/*/pickup").access(AuthorizationManagers.allOf(
                                AuthorityAuthorizationManager.hasRole("ADMIN"), AuthorityAuthorizationManager.hasAuthority(ACCESS_TOKEN)))
                        .requestMatchers(HttpMethod.GET, ORDERS + "/*").access(AuthorizationManagers.allOf(
                                AuthorityAuthorizationManager.hasAnyRole("ADMIN", "CUSTOMER"),
                                AuthorityAuthorizationManager.hasAuthority(ACCESS_TOKEN)))
                        .requestMatchers(HttpMethod.POST, ORDERS + "/*/cancel").access(AuthorizationManagers.allOf(
                                AuthorityAuthorizationManager.hasAnyRole("ADMIN", "CUSTOMER"),
                                AuthorityAuthorizationManager.hasAuthority(ACCESS_TOKEN)))
                        .requestMatchers(HttpMethod.GET, "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/docs/sales/swagger-ui.html",
                                "/docs/sales/swagger-ui/**", "/docs/sales/v3/api-docs/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(server -> server.jwt(jwt -> jwt.jwtAuthenticationConverter(authentication)))
                .build();
    }

    @Bean
    @Profile("prod")
    JwtDecoder productionJwtDecoder(@Value("${sales.auth.issuer}") String issuer,
                                @Value("${sales.auth.audience}") String clientId,
                                @Value("${sales.auth.jwks-uri}") String jwksUri) {
        return validate(NimbusJwtDecoder.withJwkSetUri(jwksUri).build(), issuer, clientId);
    }

    @Bean
    @Profile("local")
    JwtDecoder localSalesJwtDecoder(@Value("${sales.local.jwt-secret:}") String secret) {
        var bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secret.isEmpty()) {
            bytes = new byte[32];
            SECURE_RANDOM.nextBytes(bytes);
        } else if (bytes.length < 32) {
            throw new IllegalArgumentException("AUTH_LOCAL_JWT_SECRET must contain at least 32 UTF-8 bytes.");
        }
        return validate(NimbusJwtDecoder.withSecretKey(new SecretKeySpec(bytes, "HmacSHA256")).build(),
                "http://localhost/ourcar-register-local", "ourcar-register-local");
    }

    private JwtDecoder validate(NimbusJwtDecoder decoder, String issuer, String clientId) {
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<Jwt>(
                JwtValidators.createDefaultWithIssuer(issuer),
                new JwtClaimValidator<String>("sub", subject -> subject != null && !subject.isBlank() && subject.length() <= 255),
                new JwtClaimValidator<Instant>("exp", expiration -> expiration != null),
                new JwtClaimValidator<>(
                        "token_use", "access"::equals),
                new JwtClaimValidator<String>("client_id", clientId::equals),
                new JwtClaimValidator<java.util.List<String>>("aud", audience -> audience != null && audience.contains(clientId))));
        return decoder;
    }
}
