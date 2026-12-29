package com.huseyin.taskhub;

import static com.huseyin.taskhub.TestUsers.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/** The metrics named in SPEC § Session 5, requirement 2, as Prometheus scrapes them. */
@SpringBootTest(properties = "spring.grpc.client.channel.notification.target=localhost:1")
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Import(TestcontainersConfiguration.class)
class MetricsIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate transaction;

    private long owner;
    private long project;

    @BeforeEach
    void createProject() throws Exception {
        owner = TestUsers.insert(jdbc);
        String body = mvc.perform(post("/api/v1/projects")
                        .with(as(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"P\"}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        project = JsonPath.<Integer>read(body, "$.id");
    }

    @Test
    void createdTasksAreCountedOnceCommitted() throws Exception {
        double before = tasksCreated();

        createTask();
        transaction.executeWithoutResult(tx -> {
            createTask();
            tx.setRollbackOnly();
        });

        assertThat(tasksCreated()).isEqualTo(before + 1);
    }

    @Test
    void httpRequestsHaveHistogramBucketsPerRoute() throws Exception {
        assertThat(scrape().lines())
                .anyMatch(line -> line.startsWith("http_server_requests_seconds_bucket")
                        && line.contains("uri=\"/api/v1/projects\"")
                        && line.contains("le=\"0.5"));
    }

    @Test
    void grpcClientCallsHaveHistogramBucketsPerMethod() throws Exception {
        createTask();

        assertThat(scrape().lines())
                .anyMatch(line -> line.startsWith("grpc_client_seconds_bucket") && line.contains("PublishTaskEvent"));
    }

    /** Otherwise the first failure creates the series, and {@code rate()} never sees it go up. */
    @Test
    void publishFailuresAreExposedBeforeTheFirstOne() throws Exception {
        assertThat(scrape().lines())
                .anyMatch(line -> line.startsWith("taskhub_notification_publish_failures_total{")
                        && line.contains("reason=\"DEADLINE_EXCEEDED\"")
                        && line.endsWith(" 0.0"));
    }

    private void createTask() {
        try {
            mvc.perform(post("/api/v1/projects/{p}/tasks", project)
                            .with(as(owner))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"T\",\"priority\":\"LOW\"}"))
                    .andExpect(status().isCreated());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private double tasksCreated() throws Exception {
        return scrape().lines()
                .filter(line -> line.startsWith("taskhub_tasks_created_total"))
                .mapToDouble(line -> Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1)))
                .findFirst()
                .orElseThrow(() -> new AssertionError("taskhub_tasks_created_total is not exposed"));
    }

    private String scrape() throws Exception {
        return mvc.perform(get("/actuator/prometheus").with(jwt()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }
}
