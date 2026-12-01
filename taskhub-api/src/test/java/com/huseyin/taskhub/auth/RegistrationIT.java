package com.huseyin.taskhub.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huseyin.taskhub.TestcontainersConfiguration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RegistrationIT {

    private static final String PASSWORD = "correct-horse-battery";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    // Tests share one database, so every test registers users nobody else uses.
    private final String name = "u" + UUID.randomUUID().toString().substring(0, 8);

    @Test
    void flywayCreatesTheUsersTable(@Value("${spring.jpa.hibernate.ddl-auto}") String ddlAuto) {
        // The context only starts if Hibernate's validation of User against this schema passed.
        assertThat(ddlAuto).isEqualTo("validate");
        assertThat(jdbc.queryForObject(
                        "SELECT success FROM flyway_schema_history WHERE version = '1' AND script = 'V1__create_users.sql'",
                        Boolean.class))
                .isTrue();
    }

    @Test
    void registerCreatesAMemberAndNeverReturnsThePasswordOrHash() throws Exception {
        register(name, name + "@example.com", PASSWORD)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.username").value(name))
                .andExpect(jsonPath("$.email").value(name + "@example.com"))
                .andExpect(jsonPath("$.role").value("MEMBER"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(content().string(not(containsString(PASSWORD))))
                .andExpect(content().string(not(containsString("$2"))));
    }

    @Test
    void passwordIsStoredAsABcryptHash() throws Exception {
        register(name, name + "@example.com", PASSWORD).andExpect(status().isCreated());

        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE username = ?", String.class, name);
        assertThat(hash).startsWith("$2").isNotEqualTo(PASSWORD);
        assertThat(new BCryptPasswordEncoder().matches(PASSWORD, hash)).isTrue();
    }

    @Test
    void roleInTheRequestBodyIsIgnored() throws Exception {
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","email":"%s@example.com","password":"%s","role":"ADMIN"}
                                """.formatted(name, name, PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("MEMBER"));
    }

    @Test
    void duplicateUsernameIs409IgnoringCase() throws Exception {
        register(name, name + "@example.com", PASSWORD).andExpect(status().isCreated());

        register(name.toUpperCase(), "other-" + name + "@example.com", PASSWORD)
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:conflict"))
                .andExpect(jsonPath("$.detail").value("Username is already taken."));
    }

    @Test
    void duplicateEmailIs409IgnoringCase() throws Exception {
        register(name, name + "@example.com", PASSWORD).andExpect(status().isCreated());

        register("x" + name, name.toUpperCase() + "@Example.com", PASSWORD)
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:conflict"))
                .andExpect(jsonPath("$.detail").value("Email is already taken."));
    }

    @Test
    void concurrentDuplicatesGiveOne201AndOtherwise409() throws Exception {
        int callers = 8;
        CyclicBarrier start = new CyclicBarrier(callers);
        Callable<Integer> attempt = () -> {
            start.await();
            return register(name, name + "@example.com", PASSWORD)
                    .andReturn()
                    .getResponse()
                    .getStatus();
        };

        List<Integer> statuses = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(callers)) {
            for (Future<Integer> result : executor.invokeAll(Collections.nCopies(callers, attempt))) {
                statuses.add(result.get());
            }
        }

        assertThat(statuses).containsOnly(201, 409).containsOnlyOnce(201);
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
                    ab,          ok@example.com, long-enough-password, username
                    has space,   ok@example.com, long-enough-password, username
                    valid-name,  not-an-email,   long-enough-password, email
                    valid-name,  ok@example.com, short,                password
                    """)
    void invalidFieldIs400(String username, String email, String password, String field) throws Exception {
        register(username, email, password)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:validation"))
                .andExpect(jsonPath("$.errors[*].field", hasItem(field)));
    }

    @Test
    void missingFieldsAre400() throws Exception {
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("username")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("email")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("password")));
    }

    /** BCrypt accepts at most 72 bytes, and "ü" is two bytes: 40 characters are already 80 bytes. */
    @Test
    void passwordOver72BytesIs400EvenWhenItHasFewerCharacters() throws Exception {
        register(name, name + "@example.com", "ü".repeat(40))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("password")));
        register(name, name + "@example.com", "ü".repeat(36)).andExpect(status().isCreated());
    }

    private ResultActions register(String username, String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"username":"%s","email":"%s","password":"%s"}
                        """.formatted(username, email, password)));
    }
}
