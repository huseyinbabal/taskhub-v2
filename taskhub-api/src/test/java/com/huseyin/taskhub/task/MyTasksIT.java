package com.huseyin.taskhub.task;

import static com.huseyin.taskhub.TestUsers.as;
import static com.huseyin.taskhub.TestUsers.asAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huseyin.taskhub.TestUsers;
import com.huseyin.taskhub.TestcontainersConfiguration;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MyTasksIT {

    private static final String MINE = "/api/v1/tasks?assignee=me";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EntityManagerFactory entityManagerFactory;

    private long alice;
    private long bob;

    @BeforeEach
    void createUsers() {
        alice = TestUsers.insert(jdbc);
        bob = TestUsers.insert(jdbc);
    }

    @Test
    void returnsTasksAssignedToTheCallerFromEveryProjectNewestFirst() throws Exception {
        long first = insertProject("First", alice);
        long second = insertProject("Second", bob);
        insertTask(first, "older", alice, 1);
        insertTask(second, "newer", alice, 2);
        insertTask(first, "bob's", bob, 3);
        insertTask(first, "nobody's", null, 4);

        mvc.perform(get(MINE).with(as(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].title", contains("newer", "older")))
                .andExpect(jsonPath("$.content[*].projectName", contains("Second", "First")))
                .andExpect(jsonPath("$.content[0].assigneeId").value(alice))
                .andExpect(jsonPath("$.content[0].assigneeUsername").isNotEmpty())
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void adminAlsoSeesOnlyTheirOwnTasks() throws Exception {
        insertTask(insertProject("P", alice), "bob's", bob, 1);

        mvc.perform(get(MINE).with(asAdmin(alice)))
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void leavingAProjectRemovesItsTasksFromTheList() throws Exception {
        long project = insertProject("P", bob);
        insertTask(project, "was mine", alice, 1);

        jdbc.update("DELETE FROM project_members WHERE project_id = ? AND user_id = ?", project, alice);

        mvc.perform(get(MINE).with(as(alice))).andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void isPaged() throws Exception {
        long project = insertProject("P", alice);
        for (int i = 1; i <= 3; i++) {
            insertTask(project, "t" + i, alice, i);
        }

        mvc.perform(get(MINE + "&page=1&size=2").with(as(alice)))
                .andExpect(jsonPath("$.content[*].title", contains("t1")))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));
        expectInvalid("?assignee=me&page=-1", "page");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "?assignee=", "?assignee=1", "?assignee=ME"})
    void onlyAssigneeMeIsSupported(String query) throws Exception {
        expectInvalid(query, "assignee");
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get(MINE)).andExpect(status().isUnauthorized());
    }

    @Test
    void aPageOf50StaysWithin3StatementsHoweverManyProjects() throws Exception {
        for (int i = 0; i < 60; i++) {
            insertTask(insertProject("P" + i, alice), "t" + i, alice, i);
        }
        Statistics statistics =
                entityManagerFactory.unwrap(SessionFactory.class).getStatistics();

        statistics.clear();
        mvc.perform(get(MINE + "&size=50").with(as(alice)))
                .andExpect(jsonPath("$.content.length()").value(50))
                .andExpect(jsonPath("$.totalElements").value(60));

        assertThat(statistics.getPrepareStatementCount()).isBetween(1L, 3L);
    }

    private ResultActions expectInvalid(String query, String field) throws Exception {
        return mvc.perform(get("/api/v1/tasks" + query).with(as(alice)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:validation"))
                .andExpect(jsonPath("$.errors[*].field", hasItem(field)));
    }

    private long insertProject(String name, long owner) {
        long id = jdbc.queryForObject("""
                INSERT INTO projects (name, owner_id, created_at, updated_at)
                VALUES (?, ?, now(), now()) RETURNING id
                """, Long.class, name, owner);
        jdbc.update("INSERT INTO project_members (project_id, user_id) VALUES (?, ?), (?, ?)", id, alice, id, bob);
        return id;
    }

    /** {@code minute} sets the creation time, so tests control the order. */
    private void insertTask(long project, String title, Long assignee, int minute) {
        jdbc.update("""
                INSERT INTO tasks (project_id, title, status, priority, assignee_id, version, created_by, created_at,
                                   updated_at)
                VALUES (?, ?, 'TODO', 'LOW', ?, 0, ?, '2026-01-01'::timestamptz + ? * interval '1 minute', now())
                """, project, title, assignee, bob, minute);
    }
}
