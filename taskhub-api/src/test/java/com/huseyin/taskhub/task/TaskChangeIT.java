package com.huseyin.taskhub.task;

import static com.huseyin.taskhub.TestUsers.as;
import static com.huseyin.taskhub.TestUsers.asAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huseyin.taskhub.TestUsers;
import com.huseyin.taskhub.TestcontainersConfiguration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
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

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TaskChangeIT {

    private static final long MISSING = 999_999_999L;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    private long owner;
    private long creator;
    private long member;
    private long outsider;
    private long project;
    private long task;

    @BeforeEach
    void createProjectWithATask() {
        owner = TestUsers.insert(jdbc);
        creator = TestUsers.insert(jdbc);
        member = TestUsers.insert(jdbc);
        outsider = TestUsers.insert(jdbc);
        project = jdbc.queryForObject("""
                INSERT INTO projects (name, owner_id, created_at, updated_at)
                VALUES ('P', ?, now(), now()) RETURNING id
                """, Long.class, owner);
        jdbc.update(
                "INSERT INTO project_members (project_id, user_id) VALUES (?, ?), (?, ?), (?, ?)",
                project,
                owner,
                project,
                creator,
                project,
                member);
        task = jdbc.queryForObject("""
                INSERT INTO tasks (project_id, title, description, status, priority, assignee_id, due_date, version,
                                   created_by, created_at, updated_at)
                VALUES (?, 'Old', 'Old text', 'TODO', 'LOW', ?, '2020-01-01', 0, ?, '2026-01-01', '2026-01-01')
                RETURNING id
                """, Long.class, project, member, creator);
    }

    enum Operation {
        UPDATE,
        CHANGE_STATUS,
        DELETE;

        MockHttpServletRequestBuilder on(long projectId, long taskId) {
            String url = "/api/v1/projects/" + projectId + "/tasks/" + taskId;
            return switch (this) {
                case UPDATE -> json(put(url), "{\"title\":\"New\",\"priority\":\"HIGH\",\"version\":0}");
                case CHANGE_STATUS -> json(patch(url + "/status"), "{\"status\":\"DONE\"}");
                case DELETE -> delete(url);
            };
        }
    }

    @ParameterizedTest
    @EnumSource
    void accessRulesShared(Operation operation) throws Exception {
        mvc.perform(operation.on(project, task)).andExpect(status().isUnauthorized());
        expectProblem(mvc.perform(operation.on(project, task).with(as(outsider))), 403, "forbidden");
        expectProblem(mvc.perform(operation.on(MISSING, task).with(as(owner))), 404, "not-found");
        expectProblem(mvc.perform(operation.on(project, MISSING).with(as(owner))), 404, "not-found");
        long otherProject = jdbc.queryForObject("""
                INSERT INTO projects (name, owner_id, created_at, updated_at)
                VALUES ('Other', ?, now(), now()) RETURNING id
                """, Long.class, owner);
        expectProblem(mvc.perform(operation.on(otherProject, task).with(asAdmin(outsider))), 404, "not-found");
        assertThat(column("title")).isEqualTo("Old");
        assertThat(column("status")).isEqualTo("TODO");
        mvc.perform(operation.on(project, task).with(asAdmin(outsider))).andExpect(status().is2xxSuccessful());
    }

    @Test
    void updateReplacesTheFieldsAndRaisesTheVersion() throws Exception {
        LocalDate due = LocalDate.now().plusDays(3);
        String updated = update("""
                        {"title":"New","description":"New text","priority":"HIGH","assigneeId":%d,"dueDate":"%s","version":0}
                        """.formatted(owner, due))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("New"))
                .andExpect(jsonPath("$.description").value("New text"))
                .andExpect(jsonPath("$.priority").value("HIGH"))
                .andExpect(jsonPath("$.assigneeId").value(owner))
                .andExpect(jsonPath("$.dueDate").value(due.toString()))
                .andExpect(jsonPath("$.status").value("TODO"))
                .andExpect(jsonPath("$.createdBy").value(creator))
                .andExpect(jsonPath("$.version").value(1))
                .andReturn()
                .getResponse()
                .getContentAsString();

        mvc.perform(get(url()).with(as(member))).andExpect(content().json(updated, JsonCompareMode.STRICT));
        assertThat(jdbc.queryForObject("SELECT updated_at > created_at FROM tasks WHERE id = ?", Boolean.class, task))
                .isTrue();
    }

    @Test
    void missingOptionalFieldsAreCleared() throws Exception {
        update("{\"title\":\"New\",\"priority\":\"HIGH\",\"version\":0}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").isEmpty())
                .andExpect(jsonPath("$.assigneeId").isEmpty())
                .andExpect(jsonPath("$.dueDate").isEmpty());
    }

    @Test
    void staleVersionIs409AndChangesNothing() throws Exception {
        String body = "{\"title\":\"%s\",\"priority\":\"LOW\",\"version\":%d}";
        update(body.formatted("First", 0)).andExpect(status().isOk());

        expectProblem(update(body.formatted("Second", 0)), 409, "conflict");
        expectProblem(update(body.formatted("Second", 7)), 409, "conflict");

        assertThat(column("title")).isEqualTo("First");
        update(body.formatted("Third", 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));
    }

    @Test
    void concurrentUpdatesWithTheSameVersionGiveOne200AndOtherwise409() throws Exception {
        List<Integer> statuses = inParallel(
                8,
                i -> update("{\"title\":\"Writer %d\",\"priority\":\"LOW\",\"version\":0}".formatted(i))
                        .andReturn()
                        .getResponse()
                        .getStatus());

        assertThat(statuses).containsOnly(200, 409).containsOnlyOnce(200);
        assertThat(column("version")).isEqualTo("1");
    }

    @Test
    void concurrentUpdatesAndDeletesNeverFailWithA500() throws Exception {
        List<Integer> statuses = inParallel(
                8,
                i -> mvc.perform((i % 2 == 0 ? Operation.DELETE : Operation.CHANGE_STATUS)
                                .on(project, task)
                                .with(as(owner)))
                        .andReturn()
                        .getResponse()
                        .getStatus());

        assertThat(statuses).isSubsetOf(200, 204, 404, 409);
    }

    @Test
    void anOverdueTaskStaysEditableButCannotGetANewPastDate() throws Exception {
        String body = "{\"title\":\"New\",\"priority\":\"LOW\",\"dueDate\":\"%s\",\"version\":0}";
        for (String past : List.of("2020-01-02", "-999999999-01-01")) {
            expectProblem(update(body.formatted(past)), 422, "unprocessable");
        }
        update(body.formatted("2020-01-01")).andExpect(status().isOk());
    }

    @Test
    void assigneeMustBeAMember() throws Exception {
        for (long assignee : List.of(outsider, MISSING)) {
            expectProblem(
                    update("{\"title\":\"New\",\"priority\":\"LOW\",\"assigneeId\":%d,\"version\":0}"
                            .formatted(assignee)),
                    422,
                    "unprocessable");
        }
        assertThat(column("title")).isEqualTo("Old");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
                    {"priority":"LOW","version":0}                                          | title
                    {"title":"a\\u0000b","priority":"LOW","version":0}                      | title
                    {"title":"x","version":0}                                               | priority
                    {"title":"x","priority":"LOW"}                                          | version
                    {"title":"x","priority":"LOW","description":"a\\u0000b","version":0}    | description
                    {"title":"x","priority":"LOW","dueDate":"+999999999-12-31","version":0} | dueDate
                    """)
    void invalidUpdateIs400(String body, String field) throws Exception {
        expectProblem(update(body), 400, "validation").andExpect(jsonPath("$.errors[*].field", contains(field)));
    }

    @ParameterizedTest
    @EnumSource(
            value = TaskStatus.class,
            names = {"IN_PROGRESS", "DONE"})
    void memberChangesTheStatus(TaskStatus status) throws Exception {
        changeStatus("{\"status\":\"%s\"}".formatted(status))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(status.name()))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.title").value("Old"))
                .andExpect(jsonPath("$.assigneeId").value(member));
        assertThat(column("status")).isEqualTo(status.name());
    }

    @Test
    void settingTheSameStatusIsANoOp() throws Exception {
        changeStatus("{\"status\":\"TODO\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(0));
    }

    @Test
    void missingOrUnknownStatusIs400() throws Exception {
        expectProblem(changeStatus("{}"), 400, "validation");
        expectProblem(changeStatus("{\"status\":\"OPEN\"}"), 400, "malformed-request");
    }

    @Test
    void memberWhoIsNeitherOwnerNorCreatorCannotDelete() throws Exception {
        expectProblem(mvc.perform(delete(url()).with(as(member))), 403, "forbidden");

        assertThat(column("title")).isEqualTo("Old");
    }

    @Test
    void ownerOrCreatorDeletes() throws Exception {
        mvc.perform(delete(url()).with(as(creator))).andExpect(status().isNoContent());
        expectProblem(mvc.perform(get(url()).with(as(owner))), 404, "not-found");

        createProjectWithATask();
        mvc.perform(delete(url()).with(as(owner))).andExpect(status().isNoContent());
        expectProblem(mvc.perform(get(url()).with(as(owner))), 404, "not-found");
    }

    @Test
    void creatorWhoLeftTheProjectCannotDelete() throws Exception {
        jdbc.update("DELETE FROM project_members WHERE project_id = ? AND user_id = ?", project, creator);

        expectProblem(mvc.perform(delete(url()).with(as(creator))), 403, "forbidden");
    }

    private interface Attempt {
        int run(int index) throws Exception;
    }

    private static List<Integer> inParallel(int callers, Attempt attempt) throws Exception {
        CyclicBarrier start = new CyclicBarrier(callers);
        List<Callable<Integer>> calls = IntStream.range(0, callers)
                .<Callable<Integer>>mapToObj(i -> () -> {
                    start.await();
                    return attempt.run(i);
                })
                .toList();
        List<Integer> results = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(callers)) {
            for (Future<Integer> result : executor.invokeAll(calls)) {
                results.add(result.get());
            }
        }
        return results;
    }

    private String url() {
        return "/api/v1/projects/" + project + "/tasks/" + task;
    }

    private ResultActions update(String body) throws Exception {
        return mvc.perform(json(put(url()), body).with(as(member)));
    }

    private ResultActions changeStatus(String body) throws Exception {
        return mvc.perform(json(patch(url() + "/status"), body).with(as(member)));
    }

    private String column(String name) {
        return jdbc.queryForObject("SELECT " + name + "::text FROM tasks WHERE id = ?", String.class, task);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static ResultActions expectProblem(ResultActions result, int status, String type) throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:" + type));
    }
}
