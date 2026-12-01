package com.huseyin.taskhub.task;

import static com.huseyin.taskhub.TestUsers.as;
import static com.huseyin.taskhub.TestUsers.asAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huseyin.taskhub.TestUsers;
import com.huseyin.taskhub.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
class TaskListIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EntityManagerFactory entityManagerFactory;

    private long alice;
    private long bob;
    private long outsider;
    private long project;

    @BeforeEach
    void createProjectWithTwoMembers() {
        alice = TestUsers.insert(jdbc);
        bob = TestUsers.insert(jdbc);
        outsider = TestUsers.insert(jdbc);
        project = insertProject("Website");
    }

    @Test
    void itemCarriesProjectAndAssigneeNames() throws Exception {
        long assigned = insertTask("assigned", "TODO", "HIGH", bob, "2099-01-01", 1);
        insertTask("unassigned", "DONE", "LOW", null, null, 2);
        String bobsName = jdbc.queryForObject("SELECT username FROM users WHERE id = ?", String.class, bob);

        list("?sort=createdAt,asc")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(assigned))
                .andExpect(jsonPath("$.content[0].projectId").value(project))
                .andExpect(jsonPath("$.content[0].projectName").value("Website"))
                .andExpect(jsonPath("$.content[0].title").value("assigned"))
                .andExpect(jsonPath("$.content[0].description").isEmpty())
                .andExpect(jsonPath("$.content[0].status").value("TODO"))
                .andExpect(jsonPath("$.content[0].priority").value("HIGH"))
                .andExpect(jsonPath("$.content[0].assigneeId").value(bob))
                .andExpect(jsonPath("$.content[0].assigneeUsername").value(bobsName))
                .andExpect(jsonPath("$.content[0].dueDate").value("2099-01-01"))
                .andExpect(jsonPath("$.content[0].version").value(0))
                .andExpect(jsonPath("$.content[0].createdBy").value(alice))
                .andExpect(jsonPath("$.content[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$.content[0].updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.content[0].length()").value(14))
                .andExpect(jsonPath("$.content[1].assigneeId").isEmpty())
                .andExpect(jsonPath("$.content[1].assigneeUsername").isEmpty());
    }

    /** Titles encode the row: status-priority-assignee. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
                                                   | T-L-A,T-H-B,D-H-A,D-L-B,P-M-
                    status=TODO                    | T-L-A,T-H-B
                    status=IN_PROGRESS             | P-M-
                    priority=HIGH                  | T-H-B,D-H-A
                    assigneeId=A                   | T-L-A,D-H-A
                    status=TODO&priority=HIGH      | T-H-B
                    status=DONE&assigneeId=A       | D-H-A
                    priority=LOW&assigneeId=B      | D-L-B
                    status=DONE&priority=HIGH&assigneeId=A | D-H-A
                    status=IN_PROGRESS&assigneeId=A| ''
                    """)
    void filtersCombine(String query, String expected) throws Exception {
        insertTask("T-L-A", "TODO", "LOW", alice, null, 1);
        insertTask("T-H-B", "TODO", "HIGH", bob, null, 2);
        insertTask("D-H-A", "DONE", "HIGH", alice, null, 3);
        insertTask("D-L-B", "DONE", "LOW", bob, null, 4);
        insertTask("P-M-", "IN_PROGRESS", "MEDIUM", null, null, 5);
        String filter = query == null
                ? ""
                : "&"
                        + query.replace("assigneeId=A", "assigneeId=" + alice)
                                .replace("assigneeId=B", "assigneeId=" + bob);

        assertThat(titles("?sort=createdAt,asc" + filter))
                .containsExactlyElementsOf(expected.isEmpty() ? List.of() : List.of(expected.split(",")));
    }

    /** Tasks without a due date always come last, and the id breaks ties. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
                                          | d,c,b,a
                    ?sort=createdAt       | a,b,c,d
                    ?sort=createdAt,asc   | a,b,c,d
                    ?sort=createdAt,desc  | d,c,b,a
                    ?sort=dueDate         | c,a,d,b
                    ?sort=dueDate,desc    | d,a,c,b
                    ?sort=priority        | b,a,d,c
                    ?sort=priority,desc   | c,d,a,b
                    """)
    void sorts(String query, String expected) throws Exception {
        insertTask("a", "TODO", "MEDIUM", null, "2099-02-02", 1);
        insertTask("b", "TODO", "LOW", null, null, 2);
        insertTask("c", "TODO", "HIGH", null, "2099-01-01", 3);
        insertTask("d", "TODO", "MEDIUM", null, "2099-02-02", 4);

        assertThat(titles(query == null ? "" : query)).containsExactly(expected.split(","));
    }

    @ParameterizedTest
    @ValueSource(strings = {"dueDate", "createdAt", "priority"})
    void everySortWorksTogetherWithEveryFilter(String sort) throws Exception {
        insertTask("match", "TODO", "HIGH", bob, "2099-01-01", 1);
        insertTask("other", "DONE", "HIGH", bob, "2099-01-01", 2);

        assertThat(titles("?status=TODO&priority=HIGH&assigneeId=" + bob + "&sort=" + sort + ",desc"))
                .containsExactly("match");
    }

    @Test
    void pagesAreStableAndShowTheFilteredTotal() throws Exception {
        for (int i = 1; i <= 5; i++) {
            insertTask("t" + i, "TODO", "LOW", null, null, 1);
        }
        insertTask("done", "DONE", "LOW", null, null, 1);

        assertThat(titles("?status=TODO&sort=priority&page=0&size=2")).containsExactly("t1", "t2");
        assertThat(titles("?status=TODO&sort=priority&page=1&size=2")).containsExactly("t3", "t4");
        list("?status=TODO&sort=priority&page=2&size=2")
                .andExpect(jsonPath("$.content[*].title", hasItem("t5")))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3));
        list("?page=9&size=2")
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(6));
        list("?size=101").andExpect(jsonPath("$.size").value(100));
    }

    @Test
    void tasksOfOtherProjectsAreNotListed() throws Exception {
        insertTask("mine", "TODO", "LOW", null, null, 1);
        long first = project;
        project = insertProject("Other");
        insertTask("other", "TODO", "LOW", null, null, 1);
        project = first;

        assertThat(titles("")).containsExactly("mine");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
                    status=OPEN         | status
                    priority=urgent     | priority
                    assigneeId=me       | assigneeId
                    sort=title          | sort
                    sort=dueDate,up     | sort
                    sort=id;drop        | sort
                    page=-1             | page
                    """)
    void invalidQueryIs400WithoutInternals(String query, String field) throws Exception {
        list("?" + query)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:validation"))
                .andExpect(jsonPath("$.errors[*].field", hasItem(field)))
                .andExpect(content().string(not(containsString("com.huseyin"))))
                .andExpect(content().string(not(containsString("java.lang"))));
    }

    @Test
    void accessRules() throws Exception {
        String url = "/api/v1/projects/" + project + "/tasks";
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(get(url).with(as(outsider))).andExpect(status().isForbidden());
        mvc.perform(get(url).with(asAdmin(outsider))).andExpect(status().isOk());
        for (var caller : List.of(as(alice), asAdmin(outsider))) {
            mvc.perform(get("/api/v1/projects/999999999/tasks").with(caller)).andExpect(status().isNotFound());
        }
    }

    @Test
    void aPageOf50RunsAtMost3StatementsHoweverManyAssignees() throws Exception {
        for (int i = 0; i < 60; i++) {
            long assignee = TestUsers.insert(jdbc);
            addMember(assignee);
            insertTask("t" + i, "TODO", "LOW", assignee, null, i);
        }
        Statistics statistics =
                entityManagerFactory.unwrap(SessionFactory.class).getStatistics();

        statistics.clear();
        list("?size=50")
                .andExpect(jsonPath("$.content.length()").value(50))
                .andExpect(jsonPath("$.totalElements").value(60));

        assertThat(statistics.getPrepareStatementCount()).isBetween(1L, 3L);
    }

    private ResultActions list(String query) throws Exception {
        return mvc.perform(get("/api/v1/projects/" + project + "/tasks" + query).with(as(alice)));
    }

    private List<String> titles(String query) throws Exception {
        String body =
                list(query).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.content[*].title");
    }

    private long insertProject(String name) {
        long id = jdbc.queryForObject("""
                INSERT INTO projects (name, owner_id, created_at, updated_at)
                VALUES (?, ?, now(), now()) RETURNING id
                """, Long.class, name, alice);
        jdbc.update("INSERT INTO project_members (project_id, user_id) VALUES (?, ?), (?, ?)", id, alice, id, bob);
        return id;
    }

    private void addMember(long userId) {
        jdbc.update("INSERT INTO project_members (project_id, user_id) VALUES (?, ?)", project, userId);
    }

    /** {@code minute} sets the creation time, so tests control the order. */
    private long insertTask(String title, String status, String priority, Long assignee, String dueDate, int minute) {
        return jdbc.queryForObject(
                """
                INSERT INTO tasks (project_id, title, status, priority, assignee_id, due_date, version, created_by,
                                   created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?::date, 0, ?, ?::timestamptz + ? * interval '1 minute', now()) RETURNING id
                """,
                Long.class,
                project,
                title,
                status,
                priority,
                assignee,
                dueDate,
                alice,
                "2026-01-01T00:00:00Z",
                minute);
    }
}
