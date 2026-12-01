package com.huseyin.taskhub.config;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(
        controllers = SecurityFilterChainTest.GuardedController.class,
        properties = "taskhub.cors.allowed-origins=https://app.example.com")
@Import({
    SecurityFilterChainTest.GuardedController.class,
    SecurityConfig.class,
    JwtConfig.class,
    ProblemDetailSecurityHandlers.class
})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
class SecurityFilterChainTest {

    private static final String ALLOWED = "https://app.example.com";
    private static final String OTHER = "https://evil.example.com";

    @Autowired
    MockMvc mvc;

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST", "PUT", "PATCH", "DELETE"})
    void preflightFromAnAllowedOriginSucceedsWithoutAToken(String method) throws Exception {
        preflight(ALLOWED, method, "authorization, content-type, if-match")
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ALLOWED))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, containsString(method)))
                .andExpect(header().string(
                                HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, "authorization, content-type, if-match"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
    }

    @Test
    void preflightFromAnyOtherOriginIsRejected() throws Exception {
        expectForbidden(preflight(OTHER, "GET", "authorization"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    void preflightForAMethodWeDontOfferIsRejected() throws Exception {
        expectForbidden(preflight(ALLOWED, "TRACE", "authorization"));
    }

    @Test
    void actualRequestFromAnAllowedOriginCarriesTheCorsHeader() throws Exception {
        mvc.perform(get("/test/ok").header(HttpHeaders.ORIGIN, ALLOWED).with(jwt()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ALLOWED));
    }

    @Test
    void actualRequestFromAnyOtherOriginIsRejected() throws Exception {
        expectForbidden(mvc.perform(
                        get("/test/ok").header(HttpHeaders.ORIGIN, OTHER).with(jwt())))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    /** Without the CORS header a browser hides the body, so the frontend couldn't tell that its token expired. */
    @Test
    void unauthorizedResponseIsReadableByAnAllowedOrigin() throws Exception {
        expectUnauthorized(mvc.perform(get("/test/ok").header(HttpHeaders.ORIGIN, ALLOWED)))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ALLOWED));
    }

    @Test
    void requestWithoutAnOriginIsUnaffectedByCors() throws Exception {
        mvc.perform(get("/test/ok").with(jwt())).andExpect(status().isOk());
    }

    @Test
    void accessDeniedIs403ProblemDetail() throws Exception {
        expectForbidden(mvc.perform(get("/test/denied").with(jwt())))
                .andExpect(jsonPath("$.instance").value("/test/denied"))
                .andExpect(content().string(not(containsString(GuardedController.INTERNAL_REASON))));
    }

    @Test
    void authenticationFailureBelowTheFilterChainIs401ProblemDetail() throws Exception {
        expectUnauthorized(mvc.perform(get("/test/unauthenticated").with(jwt())));
    }

    private ResultActions preflight(String origin, String method, String headers) throws Exception {
        return mvc.perform(options("/test/ok")
                .header(HttpHeaders.ORIGIN, origin)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, HttpMethod.valueOf(method))
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, headers));
    }

    private static ResultActions expectForbidden(ResultActions result) throws Exception {
        return result.andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:forbidden"))
                .andExpect(jsonPath("$.status").value(403));
    }

    private static ResultActions expectUnauthorized(ResultActions result) throws Exception {
        return result.andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("Bearer")))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:unauthorized"))
                .andExpect(jsonPath("$.status").value(401));
    }

    /** Throws what method security (@PreAuthorize) throws: after the filter chain has let the request through. */
    @RestController
    static class GuardedController {

        static final String INTERNAL_REASON = "internal reason";

        @GetMapping("/test/ok")
        String ok() {
            return "ok";
        }

        @GetMapping("/test/denied")
        String denied() {
            throw new AccessDeniedException(INTERNAL_REASON);
        }

        @GetMapping("/test/unauthenticated")
        String unauthenticated() {
            throw new AuthenticationCredentialsNotFoundException(INTERNAL_REASON);
        }
    }
}
