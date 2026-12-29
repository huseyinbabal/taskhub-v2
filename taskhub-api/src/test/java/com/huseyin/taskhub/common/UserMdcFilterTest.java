package com.huseyin.taskhub.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class UserMdcFilterTest {

    private final AtomicReference<String> userIdDuringRequest = new AtomicReference<>();
    private final FilterChain recordUserId = (request, response) -> userIdDuringRequest.set(MDC.get("userId"));

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
        MDC.clear();
    }

    @Test
    void authenticatedRequestLogsWithTheTokenSubjectAndLeavesNothingBehind() throws Exception {
        authenticate(new JwtAuthenticationToken(
                Jwt.withTokenValue("t").header("alg", "none").subject("42").build()));

        filter(recordUserId);

        assertThat(userIdDuringRequest).hasValue("42");
        assertThat(MDC.get("userId")).isNull();
    }

    @Test
    void userIdIsRemovedWhenTheRequestFails() {
        authenticate(new JwtAuthenticationToken(
                Jwt.withTokenValue("t").header("alg", "none").subject("42").build()));

        assertThatThrownBy(() -> filter((request, response) -> {
                    throw new ServletException("boom");
                }))
                .hasMessage("boom");

        assertThat(MDC.get("userId")).isNull();
    }

    @Test
    void anonymousRequestHasNoUserId() throws Exception {
        authenticate(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

        filter(recordUserId);

        assertThat(userIdDuringRequest).hasValue(null);
    }

    private static void authenticate(Authentication authentication) {
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    private static void filter(FilterChain chain) throws Exception {
        new UserMdcFilter().doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), chain);
    }
}
