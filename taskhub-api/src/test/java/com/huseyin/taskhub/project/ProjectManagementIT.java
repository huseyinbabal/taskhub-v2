package com.huseyin.taskhub.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huseyin.taskhub.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProjectManagementIT {

    private static final long MISSING = 999_999_999L;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    private long owner;
    private long member;
    private long outsider;
    private long admin;
    private long project;

    @BeforeEach
    void createProjectWithOneMember() throws Exception {
        owner = insertUser("MEMBER");
        member = insertUser("MEMBER");
        outsider = insertUser("MEMBER");
        admin = insertUser("ADMIN");
        String body = mvc.perform(json(post("/api/v1/projects"), "{\"name\":\"Old\",\"description\":\"Old text\"}")
                        .with(as(owner)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        project = JsonPath.<Integer>read(body, "$.id");
        jdbc.update("INSERT INTO project_members (project_id, user_id) VALUES (?, ?)", project, member);
    }

    /** Every owner/admin-only operation, so that each rule below is checked for all of them. */
    enum Operation {
        UPDATE,
        DELETE,
        ADD_MEMBER,
        REMOVE_MEMBER;

        MockHttpServletRequestBuilder on(long projectId, long userId) {
            String url = "/api/v1/projects/" + projectId;
            return switch (this) {
                case UPDATE -> json(put(url), "{\"name\":\"New\"}");
                case DELETE -> delete(url);
                case ADD_MEMBER -> json(post(url + "/members"), "{\"userId\":%d}".formatted(userId));
                case REMOVE_MEMBER -> delete(url + "/members/" + userId);
            };
        }
    }

    @ParameterizedTest
    @EnumSource
    void memberWhoIsNotTheOwnerGets403AndNothingChanges(Operation operation) throws Exception {
        expectProblem(mvc.perform(operation.on(project, member).with(as(member))), 403, "forbidden");
        expectProblem(mvc.perform(operation.on(project, member).with(as(outsider))), 403, "forbidden");

        assertThat(name()).isEqualTo("Old");
        assertThat(members()).containsExactlyInAnyOrder(owner, member);
    }

    @ParameterizedTest
    @EnumSource
    void ownerMayDoIt(Operation operation) throws Exception {
        mvc.perform(operation.on(project, member).with(as(owner))).andExpect(status().is2xxSuccessful());
    }

    @ParameterizedTest
    @EnumSource
    void adminWhoIsNotAMemberMayDoIt(Operation operation) throws Exception {
        mvc.perform(operation.on(project, member).with(asAdmin(admin))).andExpect(status().is2xxSuccessful());
    }

    @ParameterizedTest
    @EnumSource
    void missingProjectIs404(Operation operation) throws Exception {
        expectProblem(mvc.perform(operation.on(MISSING, member).with(as(owner))), 404, "not-found");
    }

    @ParameterizedTest
    @EnumSource
    void everyOperationNeedsAToken(Operation operation) throws Exception {
        mvc.perform(operation.on(project, member)).andExpect(status().isUnauthorized());
    }

    @Test
    void updateReplacesNameAndDescriptionAndTouchesUpdatedAt() throws Exception {
        String url = "/api/v1/projects/" + project;
        String updated = mvc.perform(json(put(url), "{\"name\":\"New\"}").with(as(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("New"))
                .andExpect(jsonPath("$.description").isEmpty())
                .andExpect(jsonPath("$.ownerId").value(owner))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(Instant.parse(JsonPath.<String>read(updated, "$.updatedAt")))
                .isAfter(Instant.parse(JsonPath.<String>read(updated, "$.createdAt")));
        mvc.perform(get(url).with(as(owner))).andExpect(content().json(updated, JsonCompareMode.STRICT));
        assertThat(members()).containsExactlyInAnyOrder(owner, member);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"name\":\" \"}", "{\"name\":\"a\\u0000b\"}"})
    void invalidUpdateIs400(String body) throws Exception {
        expectProblem(mvc.perform(json(put("/api/v1/projects/" + project), body).with(as(owner))), 400, "validation");
    }

    @Test
    void deleteRemovesTheProjectAndItsMemberships() throws Exception {
        mvc.perform(Operation.DELETE.on(project, member).with(as(owner)))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        assertThat(members()).isEmpty();
        expectProblem(mvc.perform(get("/api/v1/projects/" + project).with(as(owner))), 404, "not-found");
    }

    @Test
    void addedMemberCanReadTheProject() throws Exception {
        addMember(outsider).andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/projects/" + project).with(as(outsider))).andExpect(status().isOk());
        assertThat(members()).containsExactlyInAnyOrder(owner, member, outsider);
    }

    @Test
    void addingAnExistingMemberIsANoOp() throws Exception {
        addMember(member).andExpect(status().isNoContent());
        addMember(owner).andExpect(status().isNoContent());

        assertThat(members()).containsExactlyInAnyOrder(owner, member);
    }

    @Test
    void concurrentAddsOfTheSameUserAllSucceed() throws Exception {
        int callers = 8;
        CyclicBarrier start = new CyclicBarrier(callers);
        Callable<Integer> attempt = () -> {
            start.await();
            return addMember(outsider).andReturn().getResponse().getStatus();
        };

        List<Integer> statuses = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(callers)) {
            for (Future<Integer> result : executor.invokeAll(Collections.nCopies(callers, attempt))) {
                statuses.add(result.get());
            }
        }

        assertThat(statuses).hasSize(callers).containsOnly(204);
        assertThat(members()).containsExactlyInAnyOrder(owner, member, outsider);
    }

    @Test
    void addingAnUnknownUserIs422() throws Exception {
        expectProblem(addMember(MISSING), 422, "unprocessable");
    }

    @Test
    void addingWithoutAUserIdIs400() throws Exception {
        expectProblem(
                        mvc.perform(json(post("/api/v1/projects/" + project + "/members"), "{}")
                                .with(as(owner))),
                        400,
                        "validation")
                .andExpect(jsonPath("$.errors[*].field", contains("userId")));
    }

    @Test
    void removedMemberLosesAccess() throws Exception {
        removeMember(member).andExpect(status().isNoContent());

        assertThat(members()).containsExactly(owner);
        expectProblem(mvc.perform(get("/api/v1/projects/" + project).with(as(member))), 403, "forbidden");
    }

    @Test
    void ownerCannotBeRemovedNotEvenByAnAdmin() throws Exception {
        expectProblem(removeMember(owner), 422, "unprocessable");
        expectProblem(
                mvc.perform(Operation.REMOVE_MEMBER.on(project, owner).with(asAdmin(admin))), 422, "unprocessable");

        assertThat(members()).containsExactlyInAnyOrder(owner, member);
    }

    @Test
    void removingSomeoneWhoIsNotAMemberIs404() throws Exception {
        expectProblem(removeMember(outsider), 404, "not-found");
    }

    private ResultActions addMember(long userId) throws Exception {
        return mvc.perform(Operation.ADD_MEMBER.on(project, userId).with(as(owner)));
    }

    private ResultActions removeMember(long userId) throws Exception {
        return mvc.perform(Operation.REMOVE_MEMBER.on(project, userId).with(as(owner)));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String type) throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:" + type));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String name() {
        return jdbc.queryForObject("SELECT name FROM projects WHERE id = ?", String.class, project);
    }

    private List<Long> members() {
        return jdbc.queryForList("SELECT user_id FROM project_members WHERE project_id = ?", Long.class, project);
    }

    private long insertUser(String role) {
        String name = "m" + UUID.randomUUID().toString().substring(0, 8);
        return jdbc.queryForObject("""
                INSERT INTO users (username, email, password_hash, role, created_at)
                VALUES (?, ?, 'unused', ?, now()) RETURNING id
                """, Long.class, name, name + "@example.com", role);
    }

    private static RequestPostProcessor as(long userId) {
        return token(userId, "MEMBER");
    }

    private static RequestPostProcessor asAdmin(long userId) {
        return token(userId, "ADMIN");
    }

    private static RequestPostProcessor token(long userId, String role) {
        return jwt().jwt(token -> token.subject(String.valueOf(userId)).claim("roles", List.of(role)));
    }
}
