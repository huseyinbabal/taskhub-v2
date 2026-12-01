package com.huseyin.taskhub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OpenApiIT {

    /** Every endpoint of the REST contract in SPEC § Session 2, and nothing else. */
    private static final List<String> CONTRACT = List.of(
            "post /api/v1/auth/register",
            "post /api/v1/auth/login",
            "get /api/v1/users/me",
            "get /api/v1/projects",
            "post /api/v1/projects",
            "get /api/v1/projects/{projectId}",
            "put /api/v1/projects/{projectId}",
            "delete /api/v1/projects/{projectId}",
            "post /api/v1/projects/{projectId}/members",
            "delete /api/v1/projects/{projectId}/members/{userId}",
            "get /api/v1/projects/{projectId}/tasks",
            "post /api/v1/projects/{projectId}/tasks",
            "get /api/v1/projects/{projectId}/tasks/{taskId}",
            "put /api/v1/projects/{projectId}/tasks/{taskId}",
            "patch /api/v1/projects/{projectId}/tasks/{taskId}/status",
            "delete /api/v1/projects/{projectId}/tasks/{taskId}",
            "get /api/v1/tasks");

    private static final Set<String> PUBLIC = Set.of("post /api/v1/auth/register", "post /api/v1/auth/login");

    @Autowired
    MockMvc mvc;

    private DocumentContext docs;

    @BeforeEach
    void readDocsWithoutAToken() throws Exception {
        docs = JsonPath.parse(mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    }

    @Test
    void listsExactlyTheContract() {
        assertThat(operations()).containsExactlyInAnyOrderElementsOf(CONTRACT);
    }

    @Test
    void everyOperationHasASummary() {
        for (String operation : CONTRACT) {
            assertThat((String) read(operation, "summary")).as(operation).isNotBlank();
        }
    }

    @Test
    void protectedOperationsUseBearerAuthAndPublicOnesDoNot() {
        assertThat(docs.<Map<String, String>>read("$.components.securitySchemes.bearerAuth"))
                .containsEntry("type", "http")
                .containsEntry("scheme", "bearer")
                .containsEntry("bearerFormat", "JWT");
        assertThat(docs.<List<Map<String, Object>>>read("$.security")).containsExactly(Map.of("bearerAuth", List.of()));
        for (String operation : CONTRACT) {
            Map<String, Object> details = read(operation);
            if (PUBLIC.contains(operation)) {
                assertThat(details.get("security")).as(operation).isEqualTo(List.of());
            } else {
                assertThat(details).as(operation).doesNotContainKey("security");
            }
        }
    }

    @Test
    void errorsAreDocumentedAsProblemDetail() {
        for (String operation : CONTRACT) {
            Map<String, Map<String, Object>> responses = read(operation, "responses");
            assertThat(responses).as(operation).hasSize(2).containsKey("default");
            assertThat(responses.get("default").get("content"))
                    .as(operation)
                    .isEqualTo(Map.of(
                            "application/problem+json",
                            Map.of("schema", Map.of("$ref", "#/components/schemas/ProblemDetail"))));
        }
        assertThat(docs.<Map<String, Object>>read("$.components.schemas.ProblemDetail.properties"))
                .containsOnlyKeys("type", "title", "status", "detail", "instance", "errors");
    }

    @Test
    void queryParametersAreListedOneByOneAndTheTokenIsNotAParameter() {
        List<Map<String, Object>> parameters = read("get /api/v1/projects/{projectId}/tasks", "parameters");

        assertThat(parameters)
                .extracting(parameter -> parameter.get("name"))
                .containsExactlyInAnyOrder("projectId", "status", "assigneeId", "priority", "sort", "page", "size");
    }

    @Test
    void successCodesMatchTheContract() {
        assertThat(this.<Map<String, Object>>read("post /api/v1/projects", "responses"))
                .containsKey("201");
        assertThat(this.<Map<String, Object>>read("post /api/v1/projects/{projectId}/tasks", "responses"))
                .containsKey("201");
        assertThat(this.<Map<String, Object>>read("delete /api/v1/projects/{projectId}", "responses"))
                .containsKey("204");
        assertThat(this.<Map<String, Object>>read("get /api/v1/tasks", "responses"))
                .containsKey("200");
    }

    @Test
    void swaggerUiIsPublic() throws Exception {
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs/swagger-config")).andExpect(status().isOk());
    }

    @Test
    void everythingElseStaysProtected() throws Exception {
        for (String path : List.of("/api/v1/users/me", "/api/v1/projects", "/api/v1/tasks", "/actuator/info", "/x")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    private List<String> operations() {
        List<String> operations = new ArrayList<>();
        docs.<Map<String, Map<String, Object>>>read("$.paths")
                .forEach((path, methods) -> methods.keySet().forEach(method -> operations.add(method + " " + path)));
        return operations;
    }

    private Map<String, Object> read(String operation) {
        String[] parts = operation.split(" ");
        return docs.<Map<String, Map<String, Map<String, Object>>>>read("$.paths")
                .get(parts[1])
                .get(parts[0]);
    }

    @SuppressWarnings("unchecked")
    private <T> T read(String operation, String key) {
        return (T) read(operation).get(key);
    }
}
