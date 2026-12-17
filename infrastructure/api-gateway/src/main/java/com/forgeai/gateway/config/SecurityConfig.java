package com.forgeai.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import com.forgeai.gateway.security.ApiKeyAuthenticationWebFilter;
import com.forgeai.gateway.security.ApiKeyGatewayVerifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    @Value("${forgeai.cors.allowed-origin-patterns:${CORS_ALLOWED_ORIGINS:}}")
    private String allowedOriginPatternsRaw = "";

    public SecurityConfig() {
    }

    SecurityConfig(String allowedOriginPatternsRaw) {
        this.allowedOriginPatternsRaw = allowedOriginPatternsRaw != null ? allowedOriginPatternsRaw : "";
    }

    @Autowired(required = false)
    private ApiKeyGatewayVerifier apiKeyGatewayVerifier;

    @Bean
    public SecurityWebFilterChain springSecurityFilterChain(ServerHttpSecurity http) {
        ServerHttpSecurity configured = http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers(HttpMethod.OPTIONS).permitAll()
                        .pathMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .pathMatchers("/.well-known/**").permitAll()
                        .pathMatchers("/api/v1/auth/**").permitAll()
                        .pathMatchers("/api/v1/webhooks/outbound/**").authenticated()
                        .pathMatchers("/api/v1/webhooks/**").permitAll()
                        .pathMatchers("/api/v1/github/installation-callback/**", "/api/v1/github/installation-callback").permitAll()
                        .pathMatchers("/api/v1/installations/setup-callback/**", "/api/v1/installations/setup-callback").permitAll()
                        .pathMatchers("/api/v1/ai/health", "/api/v1/ai/healthz").permitAll()
                        .anyExchange().authenticated()
                );
        if (apiKeyGatewayVerifier != null) {
            configured = configured.addFilterAt(
                    new ApiKeyAuthenticationWebFilter(apiKeyGatewayVerifier),
                    SecurityWebFiltersOrder.AUTHENTICATION);
        }
        return configured
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
                .build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> patterns = Arrays.stream((allowedOriginPatternsRaw != null ? allowedOriginPatternsRaw : "").split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        config.setAllowedOriginPatterns(patterns);
        config.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH", "HEAD"));
        config.setAllowedHeaders(Arrays.asList("*"));
        config.setExposedHeaders(Arrays.asList(
                "Authorization",
                "X-Org-Id",
                "X-User-Id",
                "X-Correlation-Id",
                "traceparent",
                "X-Total-Count",
                "X-Page",
                "X-Page-Size",
                "X-Total-Pages",
                "Content-Disposition"
        ));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
