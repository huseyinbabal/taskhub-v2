package com.huseyin.taskhub;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/**
 * In the cluster Actuator has its own port, which the Service doesn't expose. Prometheus scrapes it without a user
 * token; Istio decides who may connect (deploy/base/istio-policies.yaml). On a shared port the token stays required
 * (LoginIT).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@AutoConfigureMetrics
@Import(TestcontainersConfiguration.class)
class ManagementPortIT {

    @LocalServerPort
    int apiPort;

    @LocalManagementPort
    int managementPort;

    @Test
    void metricsNeedNoTokenOnTheManagementPort() throws Exception {
        HttpResponse<String> response = get(managementPort, "/actuator/prometheus");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("jvm_memory_used_bytes");
    }

    /** Off by default in Spring Boot; the runtime dashboard needs them. */
    @Test
    void tomcatThreadsAndConnectionsAreExposed() throws Exception {
        assertThat(get(managementPort, "/actuator/prometheus").body())
                .contains(
                        "tomcat_threads_busy_threads{",
                        "tomcat_threads_current_threads{",
                        "tomcat_threads_config_max_threads{",
                        "tomcat_connections_current_connections{");
    }

    @Test
    void probesAnswerOnTheManagementPort() throws Exception {
        assertThat(get(managementPort, "/actuator/health/liveness").statusCode())
                .isEqualTo(200);
        assertThat(get(managementPort, "/actuator/health/readiness").statusCode())
                .isEqualTo(200);
    }

    @Test
    void otherEndpointsStillNeedATokenOnTheManagementPort() throws Exception {
        assertThat(get(managementPort, "/actuator/info").statusCode()).isEqualTo(401);
    }

    @Test
    void theApiPortServesNoMetrics() throws Exception {
        assertThat(get(apiPort, "/actuator/prometheus").statusCode()).isIn(401, 404);
    }

    private static HttpResponse<String> get(int port, String path) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }
}
