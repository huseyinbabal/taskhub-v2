package com.huseyin.taskhub.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huseyin.taskhub.TestcontainersConfiguration;
import com.huseyin.taskhub.config.JwtProperties;
import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Real security filter chain, real tokens: nothing about authentication is mocked here. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LoginIT {

    private static final String PASSWORD = "correct-horse-battery";

    @Autowired
    MockMvc mvc;

    @Autowired
    JwtProperties jwtProperties;

    private final String name = "u" + UUID.randomUUID().toString().substring(0, 8);
    private int userId;

    @BeforeEach
    void registerUser() throws Exception {
        String body = mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","email":"%s@example.com","password":"%s"}
                                """.formatted(name, name, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        userId = JsonPath.read(body, "$.id");
    }

    @Test
    void loginReturnsABearerTokenWithTheAgreedClaims() throws Exception {
        String body = login(name, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(3600))
                .andExpect(jsonPath("$.length()").value(3))
                .andReturn()
                .getResponse()
                .getContentAsString();

        SignedJWT token = SignedJWT.parse(JsonPath.<String>read(body, "$.accessToken"));
        JWTClaimsSet claims = token.getJWTClaimsSet();
        assertThat(token.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.HS256);
        assertThat(claims.getClaims()).containsOnlyKeys("sub", "username", "roles", "iat", "exp");
        assertThat(claims.getSubject()).isEqualTo(String.valueOf(userId));
        assertThat(claims.getStringClaim("username")).isEqualTo(name);
        assertThat(claims.getStringListClaim("roles")).containsExactly("MEMBER");
        assertThat(Duration.between(
                        claims.getIssueTime().toInstant(),
                        claims.getExpirationTime().toInstant()))
                .isEqualTo(Duration.ofHours(1));
    }

    @Test
    void usernameIsCaseInsensitiveAtLogin() throws Exception {
        login(name.toUpperCase(), PASSWORD).andExpect(status().isOk());
    }

    @Test
    void wrongPasswordAndUnknownUserGiveTheSame401() throws Exception {
        String wrongPassword = unauthorizedBody(login(name, "wrong-password-123"));
        String unknownUser = unauthorizedBody(login("nobody-" + name, PASSWORD));

        assertThat(wrongPassword).isEqualTo(unknownUser).contains("Invalid username or password.");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"username\":\"\",\"password\":\"\"}",
                "{\"username\":\"a\\u0000b\",\"password\":\"whatever-123\"}"
            })
    void invalidLoginRequestIs400(String body) throws Exception {
        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:validation"));
    }

    @Test
    void passwordOver72BytesNeverMatches() throws Exception {
        String longest = "x".repeat(72);
        String other = "v" + name;
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","email":"%s@example.com","password":"%s"}
                                """.formatted(other, other, longest)))
                .andExpect(status().isCreated());

        login(other, longest).andExpect(status().isOk());
        login(other, longest + "y").andExpect(status().isUnauthorized());
    }

    @Test
    void meReturnsTheCallersProfile() throws Exception {
        me(accessToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(userId))
                .andExpect(jsonPath("$.username").value(name))
                .andExpect(jsonPath("$.email").value(name + "@example.com"))
                .andExpect(jsonPath("$.role").value("MEMBER"))
                .andExpect(jsonPath("$.length()").value(5));
    }

    @Test
    void missingTokenIs401() throws Exception {
        expect401(mvc.perform(get("/api/v1/users/me")));
    }

    @Test
    void garbageTokenIs401() throws Exception {
        expect401(me("not-a-jwt"));
    }

    @Test
    void expiredTokenIs401() throws Exception {
        // Two minutes ago, beyond the 60 s clock skew that the decoder allows.
        expect401(me(signed(jwtProperties.secret(), Instant.now().minusSeconds(120))));
    }

    @Test
    void tokenSignedWithAnotherKeyIs401() throws Exception {
        expect401(
                me(signed("another-secret-another-secret-123456", Instant.now().plusSeconds(600))));
    }

    @Test
    void tokenSignedByOurHelperIsAcceptedSoTheRejectionsAboveAreMeaningful() throws Exception {
        me(signed(jwtProperties.secret(), Instant.now().plusSeconds(600))).andExpect(status().isOk());
    }

    @Test
    void tamperedClaimsAre401() throws Exception {
        String[] parts = accessToken().split("\\.");
        String claims = new String(Base64.getUrlDecoder().decode(parts[1])).replace("MEMBER", "ADMIN");
        parts[1] = Base64.getUrlEncoder().withoutPadding().encodeToString(claims.getBytes());

        expect401(me(String.join(".", parts)));
    }

    @Test
    void unsignedTokenIs401() throws Exception {
        expect401(me(new PlainJWT(claims(Instant.now().plusSeconds(600))).serialize()));
    }

    @Test
    void publicRoutesNeedNoToken() throws Exception {
        // Registration and login are exercised without a token throughout this class.
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
        // Not served until T14, so 404 (not 401) proves that the security rule lets them through.
        mvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isNotFound());
    }

    @Test
    void everythingElseNeedsAToken() throws Exception {
        expect401(mvc.perform(get("/actuator/prometheus")));
        expect401(mvc.perform(get("/no-such-route")));
        expect401(mvc.perform(post("/logout")));
    }

    private ResultActions login(String username, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"username":"%s","password":"%s"}
                        """.formatted(username, password)));
    }

    private String accessToken() throws Exception {
        String body = login(name, PASSWORD).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private ResultActions me(String token) throws Exception {
        return mvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private static void expect401(ResultActions result) throws Exception {
        unauthorizedBody(result.andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("Bearer"))));
    }

    private static String unauthorizedBody(ResultActions result) throws Exception {
        return result.andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.instance").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private JWTClaimsSet claims(Instant expiresAt) {
        return new JWTClaimsSet.Builder()
                .subject(String.valueOf(userId))
                .claim("username", name)
                .claim("roles", List.of("MEMBER"))
                .issueTime(Date.from(expiresAt.minusSeconds(3600)))
                .expirationTime(Date.from(expiresAt))
                .build();
    }

    private String signed(String secret, Instant expiresAt) throws JOSEException {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims(expiresAt));
        jwt.sign(new MACSigner(secret));
        return jwt.serialize();
    }
}
