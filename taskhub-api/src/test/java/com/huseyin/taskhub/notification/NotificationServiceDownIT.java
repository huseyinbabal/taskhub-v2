package com.huseyin.taskhub.notification;

import static com.huseyin.taskhub.TestUsers.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huseyin.taskhub.TestUsers;
import com.huseyin.taskhub.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * notification-service isn't running at all (nothing listens on the target port). Every REST call keeps working, and
 * the failure shows up as {@code taskhub_notification_publish_failures_total} (SPEC § Session 3 acceptance criteria).
 */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Import(TestcontainersConfiguration.class)
class NotificationServiceDownIT {

    @DynamicPropertySource
    static void unreachableTarget(DynamicPropertyRegistry registry) {
        registry.add("spring.grpc.client.channel.notification.target", () -> "localhost:" + closedPort());
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void createTaskReturns201AndTheFailureIsCounted() throws Exception {
        long owner = TestUsers.insert(jdbc);
        double before = failuresTotal();

        long started = System.nanoTime();
        mvc.perform(post("/api/v1/projects/{p}/tasks", createProject(owner))
                        .with(as(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"nobody listens\",\"priority\":\"LOW\"}"))
                .andExpect(status().isCreated());
        Duration took = Duration.ofNanos(System.nanoTime() - started);

        assertThat(failuresTotal()).isEqualTo(before + 1);
        assertThat(took).isLessThan(Duration.ofSeconds(2));
    }

    /** Reads the counter the way Prometheus does. */
    private double failuresTotal() throws Exception {
        String metrics = mvc.perform(get("/actuator/prometheus").with(jwt()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return metrics.lines()
                .filter(line -> line.startsWith("taskhub_notification_publish_failures_total"))
                .mapToDouble(line -> Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1)))
                .sum();
    }

    private long createProject(long owner) throws Exception {
        String body = mvc.perform(post("/api/v1/projects")
                        .with(as(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"P\"}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.<Integer>read(body, "$.id");
    }

    private static int closedPort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
