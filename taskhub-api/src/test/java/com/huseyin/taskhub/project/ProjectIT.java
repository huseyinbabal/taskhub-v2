package com.huseyin.taskhub.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huseyin.taskhub.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProjectIT {

    private static final String PROJECTS = "/api/v1/projects";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    // Fresh users per test: the database is shared, so nobody else's projects show up in their lists.
    private long alice;
    private long bob;
    private long admin;

    @BeforeEach
    void createUsers() {
        alice = insertUser("MEMBER");
        bob = insertUser("MEMBER");
        admin = insertUser("ADMIN");
    }

    @Test
    void creatorBecomesOwnerAndMember() throws Exception {
        String body = create(alice, "Website", "Relaunch")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.name").value("Website"))
                .andExpect(jsonPath("$.description").value("Relaunch"))
                .andExpect(jsonPath("$.ownerId").value(alice))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.length()").value(6))
                .andReturn()
                .getResponse()
                .getContentAsString();

        int id = JsonPath.read(body, "$.id");
        assertThat(jdbc.queryForList("SELECT user_id FROM project_members WHERE project_id = ?", Long.class, id))
                .containsExactly(alice);
    }

    @Test
    void locationHeaderPointsToTheCreatedProject() throws Exception {
        String location =
                create(alice, "Website", null).andReturn().getResponse().getHeader(HttpHeaders.LOCATION);

        assertThat(location).startsWith(PROJECTS + "/");
        mvc.perform(get(location).with(member(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Website"));
    }

    @Test
    void createdAndFetchedProjectAreIdentical() throws Exception {
        String created =
                create(alice, "Website", "Relaunch").andReturn().getResponse().getContentAsString();
        int id = JsonPath.read(created, "$.id");

        mvc.perform(get(PROJECTS + "/" + id).with(member(alice)))
                .andExpect(content().json(created, JsonCompareMode.STRICT));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"name\":\"  \"}",
                "{\"name\":\"a\\u0000b\"}",
                "{\"name\":\"ok\",\"description\":\"a\\u0000b\"}"
            })
    void invalidProjectIs400(String body) throws Exception {
        mvc.perform(post(PROJECTS)
                        .with(member(alice))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:validation"));
    }

    @Test
    void lengthLimitsAreEnforced() throws Exception {
        create(alice, "n".repeat(200), "d".repeat(5000)).andExpect(status().isCreated());
        create(alice, "n".repeat(201), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains("name")));
        create(alice, "ok", "d".repeat(5001))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains("description")));
    }

    @Test
    void memberAndAdminCanGetTheProject() throws Exception {
        long id = createdId(alice, "Website");
        addMember(id, bob);

        mvc.perform(get(PROJECTS + "/" + id).with(member(bob))).andExpect(status().isOk());
        mvc.perform(get(PROJECTS + "/" + id).with(admin(admin))).andExpect(status().isOk());
    }

    @Test
    void nonMemberGets403() throws Exception {
        long id = createdId(alice, "Website");

        mvc.perform(get(PROJECTS + "/" + id).with(member(bob)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:forbidden"));
    }

    @Test
    void missingProjectIs404ForEveryone() throws Exception {
        for (RequestPostProcessor caller : List.of(member(alice), admin(admin))) {
            mvc.perform(get(PROJECTS + "/999999999").with(caller))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.type").value("urn:taskhub:problem:not-found"));
        }
    }

    @Test
    void nonNumericIdIs400WithoutInternals() throws Exception {
        mvc.perform(get(PROJECTS + "/abc").with(member(alice)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:validation"))
                .andExpect(content().string(not(containsString("java.lang"))));
    }

    @Test
    void listShowsOnlyAccessibleProjectsNewestFirst() throws Exception {
        long own = createdId(alice, "Own");
        long joined = createdId(bob, "Joined");
        addMember(joined, alice);
        createdId(bob, "Not hers");

        list(member(alice), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id", contains((int) joined, (int) own)))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void adminListsEveryProject() throws Exception {
        long first = createdId(alice, "A");
        long second = createdId(bob, "B");

        list(admin(admin), "").andExpect(jsonPath("$.content[*].id", hasItems((int) first, (int) second)));
    }

    @Test
    void pageHasTheAgreedShape() throws Exception {
        createdId(alice, "1");
        createdId(alice, "2");
        createdId(alice, "3");

        list(member(alice), "?page=1&size=2")
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$.content[*].name", contains("1")))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void sizeDefaultsTo20AndIsCappedAt100() throws Exception {
        list(member(alice), "")
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.content").isEmpty());
        list(member(alice), "?size=101").andExpect(jsonPath("$.size").value(100));
    }

    @ParameterizedTest
    @CsvSource({"page=-1,page", "size=0,size", "page=abc,page", "page=2147483647,page", "size=99999999999,size"})
    void invalidPagingIs400WithoutInternals(String query, String field) throws Exception {
        list(member(alice), "?" + query)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:taskhub:problem:validation"))
                .andExpect(jsonPath("$.errors[*].field", hasItem(field)))
                .andExpect(content().string(not(containsString("java.lang"))));
    }

    @Test
    void allEndpointsNeedAToken() throws Exception {
        mvc.perform(get(PROJECTS)).andExpect(status().isUnauthorized());
        mvc.perform(get(PROJECTS + "/1")).andExpect(status().isUnauthorized());
        mvc.perform(post(PROJECTS)).andExpect(status().isUnauthorized());
    }

    private ResultActions create(long userId, String name, String description) throws Exception {
        String body = description == null
                ? "{\"name\":\"%s\"}".formatted(name)
                : "{\"name\":\"%s\",\"description\":\"%s\"}".formatted(name, description);
        return mvc.perform(post(PROJECTS)
                .with(member(userId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private long createdId(long userId, String name) throws Exception {
        String body = create(userId, name, null)
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.<Integer>read(body, "$.id");
    }

    private ResultActions list(RequestPostProcessor caller, String query) throws Exception {
        return mvc.perform(get(PROJECTS + query).with(caller));
    }

    private void addMember(long projectId, long userId) {
        jdbc.update("INSERT INTO project_members (project_id, user_id) VALUES (?, ?)", projectId, userId);
    }

    private long insertUser(String role) {
        String name = "p" + UUID.randomUUID().toString().substring(0, 8);
        return jdbc.queryForObject("""
                INSERT INTO users (username, email, password_hash, role, created_at)
                VALUES (?, ?, 'unused', ?, now()) RETURNING id
                """, Long.class, name, name + "@example.com", role);
    }

    private static RequestPostProcessor member(long userId) {
        return token(userId, "MEMBER");
    }

    private static RequestPostProcessor admin(long userId) {
        return token(userId, "ADMIN");
    }

    private static RequestPostProcessor token(long userId, String role) {
        return jwt().jwt(token -> token.subject(String.valueOf(userId)).claim("roles", List.of(role)));
    }
}
