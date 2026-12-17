package com.forgeai.identity.infrastructure.security;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.io.IOException;
import java.util.Arrays;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Value("${forgeai.security.internal-secret:}")
    private String internalSecret = "";

    @Autowired(required = false)
    private Environment environment;

    @PostConstruct
    void validateInternalSecret() {
        if (environment != null
                && environment.acceptsProfiles(Profiles.of("prod", "production"))
                && (internalSecret == null || internalSecret.isBlank())) {
            throw new IllegalStateException("FORGEAI_INTERNAL_SECRET (forgeai.security.internal-secret) must be set in production");
        }
    }

    public static boolean isValidInternalSecret(String expected, String provided) {
        if (expected == null || expected.isBlank() || provided == null || provided.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.trim().getBytes(StandardCharsets.UTF_8),
                provided.trim().getBytes(StandardCharsets.UTF_8)
        );
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, JwtDecoder jwtDecoder) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/.well-known/jwks.json", "/api/v1/auth/**", "/error", "/actuator/health").permitAll()
                .requestMatchers("/internal/**", "/api/v1/internal/**").access((authentication, context) ->
                    new org.springframework.security.authorization.AuthorizationDecision(
                        isValidInternalSecret(internalSecret, context.getRequest().getHeader("X-ForgeAI-Internal"))
                    ))
                .anyRequest().authenticated()
            )
            .addFilterBefore(gatewayAttestedAuthenticationFilter(), BearerTokenAuthenticationFilter.class)
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt
                    .decoder(jwtDecoder)
                    .jwtAuthenticationConverter(customJwtAuthenticationConverter())
                )
                .authenticationEntryPoint((request, response, authException) -> {
                    response.setStatus(HttpStatus.UNAUTHORIZED.value());
                    response.setContentType("application/json");
                    response.getWriter().write("{\"error\": \"Unauthorized\"}");
                })
                .accessDeniedHandler((request, response, accessDeniedException) -> {
                    response.setStatus(HttpStatus.FORBIDDEN.value());
                    response.setContentType("application/json");
                    response.getWriter().write("{\"error\": \"Forbidden\"}");
                })
            )
            .exceptionHandling(exceptions -> exceptions
                .authenticationEntryPoint((request, response, authException) -> {
                    response.setStatus(HttpStatus.UNAUTHORIZED.value());
                    response.setContentType("application/json");
                    response.getWriter().write("{\"error\": \"Unauthorized\"}");
                })
                .accessDeniedHandler((request, response, accessDeniedException) -> {
                    response.setStatus(HttpStatus.FORBIDDEN.value());
                    response.setContentType("application/json");
                    response.getWriter().write("{\"error\": \"Forbidden\"}");
                })
            );

        return http.build();
    }

    private Converter<Jwt, ? extends AbstractAuthenticationToken> customJwtAuthenticationConverter() {
        return jwt -> {
            List<SimpleGrantedAuthority> authorities = new ArrayList<>();

            String role = jwt.getClaimAsString("role");
            if (role != null && !role.isBlank()) {
                authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
            }

            List<String> permissions = jwt.getClaimAsStringList("permissions");
            if (permissions != null) {
                permissions.forEach(p -> authorities.add(new SimpleGrantedAuthority(p)));
            }

            UUID principal;
            try {
                principal = UUID.fromString(jwt.getSubject());
            } catch (Exception e) {
                return new JwtAuthenticationToken(jwt, authorities);
            }

            return new JwtAuthenticationToken(jwt, authorities, principal.toString()) {
                @Override
                public Object getPrincipal() {
                    return principal;
                }
            };
        };
    }

    private OncePerRequestFilter gatewayAttestedAuthenticationFilter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(
                    HttpServletRequest request,
                    HttpServletResponse response,
                    FilterChain filterChain) throws ServletException, IOException {
                String authHeader = request.getHeader("Authorization");
                if ((authHeader == null || !authHeader.startsWith("Bearer "))
                        && SecurityContextHolder.getContext().getAuthentication() == null
                        && isValidInternalSecret(internalSecret, request.getHeader("X-ForgeAI-Internal"))) {
                    String rawUserId = request.getHeader("X-User-Id");
                    if (rawUserId != null && !rawUserId.isBlank()) {
                        try {
                            UUID userId = UUID.fromString(rawUserId.trim());
                            List<SimpleGrantedAuthority> authorities = new ArrayList<>();
                            String perms = request.getHeader("X-Permissions");
                            if (perms != null && !perms.isBlank()) {
                                Arrays.stream(perms.split(","))
                                        .map(String::trim)
                                        .filter(s -> !s.isEmpty())
                                        .map(SimpleGrantedAuthority::new)
                                        .forEach(authorities::add);
                            }
                            var authToken = new UsernamePasswordAuthenticationToken(userId, null, authorities);
                            SecurityContextHolder.getContext().setAuthentication(authToken);
                        } catch (IllegalArgumentException ignored) {
                            // Invalid UUID leaves request unauthenticated
                        }
                    }
                }
                filterChain.doFilter(request, response);
            }
        };
    }
}
