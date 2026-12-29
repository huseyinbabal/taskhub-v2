package com.huseyin.taskhub;

import static com.huseyin.taskhub.TestUsers.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import java.sql.Connection;
import java.time.Duration;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** Every wait for the database ends, and ends in a ProblemDetail (SPEC § Session 5, requirement 7). */
@SpringBootTest(
        properties = {
            "spring.datasource.hikari.data-source-properties.options=-c statement_timeout=500ms",
            "spring.datasource.hikari.connection-timeout=500",
            "spring.datasource.hikari.maximum-pool-size=3",
            "spring.flyway.locations=classpath:db/migration,classpath:db/slow-migration"
        })
@AutoConfigureMockMvc
@Import(TimeoutsIT.SlowEndpoints.class)
class TimeoutsIT {

    /** Not a {@code @ServiceConnection}: that gives Flyway its own connection, but in production it uses the pool. */
    private static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

    private static final Duration LIMIT = Duration.ofSeconds(5);

    @DynamicPropertySource
    static void dataSource(DynamicPropertyRegistry registry) {
        postgres.start();
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @AfterAll
    static void stopPostgres() {
        postgres.stop();
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    DataSource dataSource;

    @ParameterizedTest
    @ValueSource(strings = {"/test/slow-jdbc", "/test/slow-jpa"})
    void aSlowQueryIsCancelledAndAnsweredWithAProblem(String path) {
        assertTimeoutPreemptively(
                LIMIT,
                () -> mvc.perform(get(path).with(jwt()))
                        .andExpect(status().isServiceUnavailable())
                        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                        .andExpect(jsonPath("$.type").value("urn:taskhub:problem:unavailable"))
                        .andExpect(jsonPath("$.detail").value("The service is busy. Please try again.")));
    }

    @Test
    void aRequestThatGetsNoConnectionIsAnsweredWithAProblem() throws Exception {
        long user = TestUsers.insert(jdbc);
        // The whole pool (Flyway needs more than one connection, so it can't be smaller).
        try (Connection first = dataSource.getConnection();
                Connection second = dataSource.getConnection();
                Connection third = dataSource.getConnection()) {
            assertThat(List.of(first, second, third)).doesNotContainNull();

            assertTimeoutPreemptively(
                    LIMIT,
                    () -> mvc.perform(get("/api/v1/projects").with(as(user)))
                            .andExpect(status().isServiceUnavailable())
                            .andExpect(jsonPath("$.type").value("urn:taskhub:problem:unavailable")));
        }
    }

    /** V900 in db/slow-migration sleeps longer than the statement timeout. */
    @Test
    void migrationsMayTakeLonger() {
        assertThat(jdbc.queryForObject(
                        "SELECT success FROM flyway_schema_history WHERE version = '900'", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SHOW statement_timeout", String.class)).isEqualTo("500ms");
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class SlowEndpoints {

        @Bean
        SlowRepository slowRepository(JdbcTemplate jdbc, EntityManager entityManager) {
            return new SlowRepository(jdbc, entityManager);
        }

        @Bean
        SlowController slowController(SlowRepository repository) {
            return new SlowController(repository);
        }
    }

    /** {@code @Repository}, so that Spring translates JPA exceptions as it does for the app's own repositories. */
    @Repository
    static class SlowRepository {

        private final JdbcTemplate jdbc;
        private final EntityManager entityManager;

        SlowRepository(JdbcTemplate jdbc, EntityManager entityManager) {
            this.jdbc = jdbc;
            this.entityManager = entityManager;
        }

        void jdbc() {
            jdbc.execute("SELECT pg_sleep(10)");
        }

        void jpa() {
            entityManager.createNativeQuery("SELECT 1 FROM pg_sleep(10)").getResultList();
        }
    }

    @RestController
    static class SlowController {

        private final SlowRepository repository;

        SlowController(SlowRepository repository) {
            this.repository = repository;
        }

        @GetMapping("/test/slow-jdbc")
        void jdbc() {
            repository.jdbc();
        }

        @GetMapping("/test/slow-jpa")
        void jpa() {
            repository.jpa();
        }
    }
}
