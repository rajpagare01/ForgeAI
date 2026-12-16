package com.forgeai.gateway.config;

import com.forgeai.gateway.filter.GatewayTenantFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.data.redis.core.ReactiveRedisOperations;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.reactive.function.client.WebClient;

import java.lang.reflect.Method;
import java.util.Properties;

import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class GatewaySecurityConfigurationTest {

    @Test
    @DisplayName("CORS binds externalized origin patterns and trims whitespace")
    void corsUsesConfiguredAllowedOriginPatterns() {
        SecurityConfig config = new SecurityConfig("https://app.forgeai.dev, https://*.forgeai.dev");
        CorsConfigurationSource source = config.corsConfigurationSource();

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/projects").build());
        CorsConfiguration cors = source.getCorsConfiguration(exchange);

        assertThat(cors).isNotNull();
        assertThat(cors.getAllowedOriginPatterns())
                .containsExactly("https://app.forgeai.dev", "https://*.forgeai.dev");
    }

    @Test
    @DisplayName("CORS defaults to empty list when unconfigured so prod does not leak localhost wildcard")
    void corsEmptyWhenUnconfigured() {
        SecurityConfig config = new SecurityConfig("");
        CorsConfigurationSource source = config.corsConfigurationSource();

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/projects").build());
        CorsConfiguration cors = source.getCorsConfiguration(exchange);

        assertThat(cors).isNotNull();
        assertThat(cors.getAllowedOriginPatterns()).isEmpty();
    }

    @Test
    @DisplayName("GatewayTenantFilter fails fast on startup in prod profile when FORGEAI_INTERNAL_SECRET is missing")
    @SuppressWarnings("unchecked")
    void failsFastInProdWhenInternalSecretMissing() throws Exception {
        MockEnvironment prodEnv = new MockEnvironment().withProperty("spring.profiles.active", "prod");
        prodEnv.setActiveProfiles("prod");
        GatewayTenantFilter filter = new GatewayTenantFilter(
                mock(ReactiveJwtDecoder.class),
                mock(ReactiveRedisOperations.class),
                WebClient.builder(),
                "",
                prodEnv
        );

        Method validate = GatewayTenantFilter.class.getDeclaredMethod("validateConfiguration");
        validate.setAccessible(true);

        assertThatThrownBy(() -> validate.invoke(filter))
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("CORS exposes pagination & export headers and Gateway routes /api/v1/sprints/** and /api/v1/milestones/** to project-service")
    void exposesPaginationHeadersAndRoutesSprintsAndMilestones() {
        SecurityConfig config = new SecurityConfig("https://app.forgeai.dev");
        CorsConfigurationSource source = config.corsConfigurationSource();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/projects").build());
        CorsConfiguration cors = source.getCorsConfiguration(exchange);

        assertThat(cors).isNotNull();
        assertThat(cors.getExposedHeaders()).contains(
                "X-Total-Count", "X-Page", "X-Page-Size", "X-Total-Pages", "Content-Disposition"
        );

        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties props = yaml.getObject();
        assertThat(props).isNotNull();

        String projectServicePredicates = "";
        for (int i = 0; i < 20; i++) {
            String id = props.getProperty("spring.cloud.gateway.routes[" + i + "].id");
            if ("project-service".equals(id)) {
                projectServicePredicates = props.getProperty(
                        "spring.cloud.gateway.routes[" + i + "].predicates[0]", "");
                break;
            }
        }
        assertThat(projectServicePredicates)
                .contains("/api/v1/projects/**")
                .contains("/api/v1/requirements/**")
                .contains("/api/v1/tasks/**")
                .contains("/api/v1/sprints/**")
                .contains("/api/v1/milestones/**");
    }
}
