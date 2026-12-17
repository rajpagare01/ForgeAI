package com.forgeai.gateway.security;

import com.forgeai.gateway.filter.GatewayTenantFilter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Authenticates X-API-Key requests when Authorization Bearer token is absent, storing verified context
 * in exchange attributes for GatewayTenantFilter header injection.
 */
public class ApiKeyAuthenticationWebFilter implements WebFilter {

    private final ApiKeyGatewayVerifier verifier;

    public ApiKeyAuthenticationWebFilter(ApiKeyGatewayVerifier verifier) {
        this.verifier = verifier;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (GatewayTenantFilter.isPublicRoute(exchange.getRequest())) {
            return chain.filter(exchange);
        }
        String authHeader = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        String apiKey = exchange.getRequest().getHeaders().getFirst("X-API-Key");

        if ((authHeader != null && authHeader.startsWith("Bearer ")) || apiKey == null || apiKey.isBlank()) {
            return chain.filter(exchange);
        }

        if (verifier == null || !apiKey.startsWith("fai_")) {
            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            return exchange.getResponse().setComplete();
        }

        return verifier.verify(apiKey)
                .flatMap(ctx -> {
                    exchange.getAttributes().put(ApiKeyGatewayVerifier.ATTR_VERIFIED_API_KEY, ctx);
                    List<SimpleGrantedAuthority> authorities = ctx.scopes().stream()
                            .map(SimpleGrantedAuthority::new)
                            .toList();
                    var auth = new UsernamePasswordAuthenticationToken(ctx.userId(), null, authorities);
                    return chain.filter(exchange)
                            .contextWrite(ReactiveSecurityContextHolder.withAuthentication(auth));
                })
                .switchIfEmpty(Mono.defer(() -> {
                    exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
                    return exchange.getResponse().setComplete();
                }));
    }
}
