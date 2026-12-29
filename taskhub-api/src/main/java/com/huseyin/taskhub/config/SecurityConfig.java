package com.huseyin.taskhub.config;

import jakarta.servlet.DispatcherType;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.actuate.autoconfigure.web.server.ManagementPortType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

/** Stateless resource server: every route needs a token unless listed here (SPEC § Session 2, Security rules). */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    private static final String[] PUBLIC_ROUTES = {
        "/api/v1/auth/**", "/actuator/health/**", "/v3/api-docs/**", "/swagger-ui/**"
    };
    private static final String METRICS_ROUTE = "/actuator/prometheus";

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http, ProblemDetailSecurityHandlers handlers, CorsProperties cors, Environment environment)
            throws Exception {
        // Prometheus has no user token. It may scrape without one only where Actuator has a port of its own, which
        // the Service doesn't expose and Istio guards (deploy/base/istio-policies.yaml).
        boolean ownActuatorPort = ManagementPortType.get(environment) == ManagementPortType.DIFFERENT;
        return http.csrf(AbstractHttpConfigurer::disable) // no cookies, so nothing for CSRF to abuse
                .addFilter(corsFilter(cors, handlers))
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> {
                    requests.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll();
                    requests.requestMatchers(PUBLIC_ROUTES).permitAll();
                    if (ownActuatorPort) {
                        requests.requestMatchers(METRICS_ROUTE).permitAll();
                    }
                    requests.anyRequest().authenticated();
                })
                .exceptionHandling(exceptions ->
                        exceptions.authenticationEntryPoint(handlers).accessDeniedHandler(handlers))
                .oauth2ResourceServer(server -> server.authenticationEntryPoint(handlers)
                        .accessDeniedHandler(handlers)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(rolesFromClaim())))
                .build();
    }

    /** Runs before authentication, because a browser sends preflight requests without a token. */
    private static CorsFilter corsFilter(CorsProperties properties, ProblemDetailSecurityHandlers handlers) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(properties.allowedOrigins());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        config.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, HttpHeaders.IF_MATCH));
        config.setExposedHeaders(List.of(HttpHeaders.LOCATION));
        config.setMaxAge(Duration.ofHours(1));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        CorsFilter filter = new CorsFilter(source);
        filter.setCorsProcessor(new ProblemDetailCorsProcessor(handlers));
        return filter;
    }

    /** {@code "roles": ["ADMIN"]} becomes the authority {@code ROLE_ADMIN}. */
    static JwtAuthenticationConverter rolesFromClaim() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("roles");
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }
}
