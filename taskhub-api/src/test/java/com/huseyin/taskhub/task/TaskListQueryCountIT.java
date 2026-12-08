package com.huseyin.taskhub.task;

import static com.huseyin.taskhub.TestUsers.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huseyin.taskhub.TestUsers;
import com.huseyin.taskhub.TestcontainersConfiguration;
import com.huseyin.taskhub.support.SqlStatementCounter;
import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/**
 * N+1 guard (SPEC § Session 3, test-strategy): a page of 50 tasks costs the same few statements however many
 * assignees and projects it names. Budget: the membership check, the rows (names joined in) and the count.
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TaskListQueryCountIT {

    private static final int TASKS = 50;
    private static final long BUDGET = 3;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EntityManagerFactory entityManagerFactory;

    private SqlStatementCounter statements;
    private long owner;

    @BeforeEach
    void setUp() {
        statements = new SqlStatementCounter(entityManagerFactory);
        owner = TestUsers.insert(jdbc);
    }

    /** 50 tasks in one project, spread over 10 assignees (and a few unassigned), each sort and filter variant. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "&sort=createdAt,asc",
                "&sort=dueDate,asc",
                "&sort=priority,desc",
                "&status=TODO",
                "&priority=HIGH",
            })
    void projectTaskListStaysWithinTheBudget(String variant) throws Exception {
        long project = insertProject("Project with many assignees");
        List<Long> assignees = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            long assignee = TestUsers.insert(jdbc);
            addMember(project, assignee);
            assignees.add(assignee);
        }
        for (int i = 0; i < TASKS; i++) {
            Long assignee = i % 6 == 5 ? null : assignees.get(i % assignees.size());
            insertTask(project, "t" + i, assignee, i % 2 == 0 ? "HIGH" : "LOW", i);
        }

        long count = statements.count(() -> mvc.perform(get("/api/v1/projects/{p}/tasks?size=50" + variant, project)
                        .with(as(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].projectName").value("Project with many assignees")));

        assertThat(count).isBetween(1L, BUDGET);
    }

    @Test
    void projectTaskListReturnsTheNamesItPromises() throws Exception {
        long project = insertProject("Named");
        long assignee = TestUsers.insert(jdbc);
        addMember(project, assignee);
        for (int i = 0; i < TASKS; i++) {
            insertTask(project, "t" + i, assignee, "LOW", i);
        }

        mvc.perform(get("/api/v1/projects/{p}/tasks?size=50", project).with(as(owner)))
                .andExpect(jsonPath("$.content.length()").value(TASKS))
                .andExpect(jsonPath("$.content[0].assigneeUsername").isNotEmpty());
    }

    /** 50 tasks assigned to one user across 10 projects: every row names its project. */
    @Test
    void myTasksStaysWithinTheBudget() throws Exception {
        long me = TestUsers.insert(jdbc);
        List<Long> projects = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            long project = insertProject("P" + i);
            addMember(project, me);
            projects.add(project);
        }
        for (int i = 0; i < TASKS; i++) {
            insertTask(projects.get(i % projects.size()), "t" + i, me, "LOW", i);
        }

        long count = statements.count(
                () -> mvc.perform(get("/api/v1/tasks?assignee=me&size=50").with(as(me)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.content.length()").value(TASKS))
                        .andExpect(jsonPath("$.content[0].projectName").isNotEmpty()));

        assertThat(count).isBetween(1L, BUDGET);
    }

    private long insertProject(String name) {
        long id = jdbc.queryForObject("""
                INSERT INTO projects (name, owner_id, created_at, updated_at)
                VALUES (?, ?, now(), now()) RETURNING id
                """, Long.class, name, owner);
        addMember(id, owner);
        return id;
    }

    private void addMember(long project, long user) {
        jdbc.update("INSERT INTO project_members (project_id, user_id) VALUES (?, ?)", project, user);
    }

    /** {@code minute} sets the creation time; due dates vary so the dueDate sort has work to do. */
    private void insertTask(long project, String title, Long assignee, String priority, int minute) {
        jdbc.update("""
                INSERT INTO tasks (project_id, title, status, priority, assignee_id, due_date, version, created_by,
                                   created_at, updated_at)
                VALUES (?, ?, 'TODO', ?, ?, CASE WHEN ? % 3 = 0 THEN NULL ELSE DATE '2027-01-01' + ? END, 0, ?,
                        '2026-01-01'::timestamptz + ? * interval '1 minute', now())
                """, project, title, priority, assignee, minute, minute, owner, minute);
    }
}
