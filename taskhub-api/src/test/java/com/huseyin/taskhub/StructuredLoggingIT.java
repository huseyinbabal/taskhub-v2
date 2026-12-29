package com.huseyin.taskhub;

import static com.huseyin.taskhub.TestUsers.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** What really reaches stdout (SPEC § Session 5, requirement 1). */
@SpringBootTest(
        properties = {
            // Nothing listens there, so creating a task logs a warning.
            "spring.grpc.client.channel.notification.target=localhost:1",
            // Spring logs request and response bodies at this level, so the secrets test has something to catch.
            "logging.level.org.springframework.web=DEBUG",
            "logging.level.com.huseyin.taskhub=DEBUG"
        })
@AutoConfigureMockMvc(print = MockMvcPrint.NONE) // its request dump would end up in the captured output
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class StructuredLoggingIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void authenticatedRequestLogsOneJsonObjectPerLineWithTraceAndUser(CapturedOutput output) throws Exception {
        long owner = TestUsers.insert(jdbc);
        String project = send("/api/v1/projects", "{\"name\":\"P\"}", owner)
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        send(
                        "/api/v1/projects/" + JsonPath.<Integer>read(project, "$.id") + "/tasks",
                        "{\"title\":\"nobody listens\",\"priority\":\"LOW\"}",
                        owner)
                .andExpect(status().isCreated());

        List<Map<String, Object>> lines = output.getOut()
                .lines()
                .map(line -> JsonPath.<Map<String, Object>>read(line, "$"))
                .toList();
        assertThat(lines)
                .filteredOn(line -> String.valueOf(line.get("message")).startsWith("Could not notify"))
                .singleElement()
                .satisfies(line -> {
                    assertThat(line).containsEntry("userId", String.valueOf(owner));
                    assertThat((String) line.get("traceId")).matches("[0-9a-f]{32}");
                    assertThat((String) line.get("spanId")).matches("[0-9a-f]{16}");
                    assertThat(JsonPath.<String>read(line, "$.service.name")).isEqualTo("taskhub-api");
                });
    }

    @Test
    void passwordsAndTokensAreNeverLogged(CapturedOutput output) throws Exception {
        String name = "u" + UUID.randomUUID().toString().substring(0, 8);
        String password = "secret-" + UUID.randomUUID();
        String wrongPassword = "wrong-" + UUID.randomUUID();
        String shortPassword = "sh0rt!";

        register(name, shortPassword).andExpect(status().isBadRequest());
        register(name, password).andExpect(status().isCreated());
        register(name, password).andExpect(status().isConflict());
        login(name, wrongPassword).andExpect(status().isUnauthorized());
        String body = login(name, password)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(output)
                .contains("LoginRequest[username=" + name + ", password=***]") // the bodies were logged at all
                .doesNotContain(password, wrongPassword, shortPassword, JsonPath.<String>read(body, "$.accessToken"));
    }

    private ResultActions register(String name, String password) throws Exception {
        return send(
                "/api/v1/auth/register",
                "{\"username\":\"%s\",\"email\":\"%s@example.com\",\"password\":\"%s\"}"
                        .formatted(name, name, password),
                null);
    }

    private ResultActions login(String name, String password) throws Exception {
        return send("/api/v1/auth/login", "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(name, password), null);
    }

    private ResultActions send(String path, String json, Long user) throws Exception {
        var request = post(path).contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(user == null ? request : request.with(as(user)));
    }
}
