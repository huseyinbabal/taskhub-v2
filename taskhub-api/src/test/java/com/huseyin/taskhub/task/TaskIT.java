package com.huseyin.taskhub.task;

import static com.huseyin.taskhub.TestUsers.as;
import static com.huseyin.taskhub.TestUsers.asAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huseyin.taskhub.TestUsers;
import com.huseyin.taskhub.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TaskIT {

    private static final long MISSING = 999_999_999L;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    private long owner;
    private long member;
    private long outsider;
    private long project;

    @BeforeEach
    void createProjectWithOneMember() throws Exception {
        owner = TestUsers.insert(jdbc);
        member = TestUsers.insert(jdbc);
        outsider = TestUsers.insert(jdbc);
        project = createProject();
    }

    @Test
    void memberCreatesATaskWithDefaults() throws Exception {
        create(member, "{\"title\":\"Write docs\",\"priority\":\"HIGH\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.projectId").value(project))
                .andExpect(jsonPath("$.title").value("Write docs"))
                .andExpect(jsonPath("$.description").value(nullValue()))
                .andExpect(jsonPath("$.status").value("TODO"))
                .andExpect(jsonPath("$.priority").value("HIGH"))
                .andExpect(jsonPath("$.assigneeId").value(nullValue()))
                .andExpect(jsonPath("$.dueDate").value(nullValue()))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.createdBy").value(member))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.length()").value(12));
    }

    @Test
    void locationLeadsToTheIdenticalTaskWithAllFields() throws Exception {
        LocalDate due = LocalDate.now().plusDays(7);
        var response = create(owner, """
                        {"title":"Ship","description":"v1","priority":"LOW","assigneeId":%d,"dueDate":"%s"}
                        """.formatted(member, due))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assigneeId").value(member))
                .andExpect(jsonPath("$.dueDate").value(due.toString()))
                .andReturn()
                .getResponse();

        String location = response.getHeader(HttpHeaders.LOCATION);
        assertThat(location).isEqualTo(tasks() + "/" + JsonPath.read(response.getContentAsString(), "$.id"));
        mvc.perform(get(location).with(as(member)))
                .andExpect(status().isOk())
                .andExpect(content().json(response.getContentAsString(), JsonCompareMode.STRICT));
    }

    @Test
    void nonMemberGets403() throws Exception {
        long task = createdId(null);

        expectProblem(create(outsider, "{\"title\":\"x\",\"priority\":\"LOW\"}"), 403, "forbidden");
        expectProblem(mvc.perform(get(tasks() + "/" + task).with(as(outsider))), 403, "forbidden");
    }

    @Test
    void adminHasAccessWithoutMembership() throws Exception {
        long task = createdId(null);

        mvc.perform(get(tasks() + "/" + task).with(asAdmin(outsider))).andExpect(status().isOk());
    }

    @Test
    void missingProjectOrTaskIs404() throws Exception {
        String missingProject = "/api/v1/projects/" + MISSING + "/tasks";
        expectProblem(mvc.perform(get(missingProject + "/1").with(as(owner))), 404, "not-found");
        expectProblem(
                mvc.perform(post(missingProject)
                        .with(as(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"x\",\"priority\":\"LOW\"}")),
                404,
                "not-found");
        expectProblem(mvc.perform(get(tasks() + "/" + MISSING).with(as(owner))), 404, "not-found");
    }

    @Test
    void taskOfAnotherProjectIs404() throws Exception {
        long task = createdId(null);
        long otherProject = createProject();

        expectProblem(
                mvc.perform(get("/api/v1/projects/" + otherProject + "/tasks/" + task)
                        .with(as(owner))),
                404,
                "not-found");
    }

    @Test
    void assigneeMustBeAMember() throws Exception {
        for (long assignee : List.of(outsider, MISSING)) {
            expectProblem(
                    create(owner, "{\"title\":\"x\",\"priority\":\"LOW\",\"assigneeId\":%d}".formatted(assignee)),
                    422,
                    "unprocessable");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tasks WHERE project_id = ?", Integer.class, project))
                .isZero();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
                    {"priority":"LOW"}                                          | title
                    {"title":" ","priority":"LOW"}                              | title
                    {"title":"a\\u0000b","priority":"LOW"}                      | title
                    {"title":"x"}                                               | priority
                    {"title":"x","priority":"LOW","description":"a\\u0000b"}    | description
                    {"title":"x","priority":"LOW","dueDate":"2020-01-01"}       | dueDate
                    {"title":"x","priority":"LOW","dueDate":"+999999999-12-31"} | dueDate
                    """)
    void invalidTaskIs400(String body, String field) throws Exception {
        expectProblem(create(owner, body), 400, "validation").andExpect(jsonPath("$.errors[*].field", contains(field)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"title\":\"x\",\"priority\":\"URGENT\"}",
                "{\"title\":\"x\",\"priority\":\"LOW\",\"dueDate\":\"tomorrow\"}"
            })
    void unknownEnumOrBadDateIs400(String body) throws Exception {
        expectProblem(create(owner, body), 400, "malformed-request");
    }

    @Test
    void lengthLimitsAreEnforced() throws Exception {
        String body = "{\"title\":\"%s\",\"description\":\"%s\",\"priority\":\"LOW\"}";
        create(owner, body.formatted("t".repeat(200), "d".repeat(5000))).andExpect(status().isCreated());
        expectProblem(create(owner, body.formatted("t".repeat(201), "d")), 400, "validation");
        expectProblem(create(owner, body.formatted("t", "d".repeat(5001))), 400, "validation");
    }

    @Test
    void removingAMemberUnassignsTheirTasksInThatProjectOnly() throws Exception {
        long theirs = createdId(member);
        long someoneElses = createdId(owner);
        long firstProject = project;
        project = createProject();
        long inOtherProject = createdId(member);

        mvc.perform(delete("/api/v1/projects/" + firstProject + "/members/" + member)
                        .with(as(owner)))
                .andExpect(status().isNoContent());

        assertThat(assigneeOf(theirs)).isNull();
        assertThat(assigneeOf(someoneElses)).isEqualTo(owner);
        assertThat(assigneeOf(inOtherProject)).isEqualTo(member);
    }

    @Test
    void deletingAProjectDeletesItsTasks() throws Exception {
        long assigned = createdId(member);
        long unassigned = createdId(null);

        mvc.perform(delete("/api/v1/projects/" + project).with(as(owner))).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM tasks WHERE id IN (?, ?)", Integer.class, assigned, unassigned))
                .isZero();
    }

    @Test
    void bothEndpointsNeedAToken() throws Exception {
        mvc.perform(post(tasks())).andExpect(status().isUnauthorized());
        mvc.perform(get(tasks() + "/1")).andExpect(status().isUnauthorized());
    }

    private String tasks() {
        return "/api/v1/projects/" + project + "/tasks";
    }

    private ResultActions create(long userId, String body) throws Exception {
        return mvc.perform(post(tasks())
                .with(as(userId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private long createdId(Long assignee) throws Exception {
        String body = create(owner, "{\"title\":\"x\",\"priority\":\"LOW\",\"assigneeId\":%s}".formatted(assignee))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.<Integer>read(body, "$.id");
    }

    private long createProject() throws Exception {
        String body = mvc.perform(post("/api/v1/projects")
                        .with(as(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"P\"}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        long id = JsonPath.<Integer>read(body, "$.id");
        jdbc.update("INSERT INTO project_members (project_id, user_id) VALUES (?, ?)", id, member);
        return id;
    }

    private Long assigneeOf(long taskId) {
        return jdbc.queryForObject("SELECT assignee_id FROM tasks WHERE id = ?", Long.class, taskId);
    }

    private static ResultActions expectProblem(ResultActions result, int status, String type) throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:" + type));
    }
}
