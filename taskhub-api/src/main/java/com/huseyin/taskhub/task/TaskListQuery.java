package com.huseyin.taskhub.task;

import com.huseyin.taskhub.common.PageQuery;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.stereotype.Component;

/**
 * Reads a page of tasks with project and assignee names in one query plus a count, so there is nothing to lazy-load
 * per row. Only the filters in use become part of the WHERE clause, which keeps the indexes usable.
 */
@Component
class TaskListQuery {

    private static final String SELECT = """
            select t.id, t.projectId, p.name, t.title, t.description, t.status, t.priority, t.assigneeId, u.username,
                   t.dueDate, t.version, t.createdBy, t.createdAt, t.updatedAt
            from Task t
            join Project p on p.id = t.projectId
            left join User u on u.id = t.assigneeId
            """;

    private final EntityManager entityManager;

    TaskListQuery(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    Page<TaskListItemResponse> inProject(Long projectId, TaskFilter filter, PageQuery pageQuery) {
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("projectId", projectId);
        putIfPresent(parameters, "status", filter.status());
        putIfPresent(parameters, "assigneeId", filter.assigneeId());
        putIfPresent(parameters, "priority", filter.priority());
        return find(parameters, filter.sort(), pageQuery);
    }

    Page<TaskListItemResponse> assignedTo(Long userId, PageQuery pageQuery) {
        return find(Map.of("assigneeId", userId), TaskFilter.NEWEST_FIRST, pageQuery);
    }

    private Page<TaskListItemResponse> find(Map<String, Object> parameters, String sort, PageQuery pageQuery) {
        Pageable page = pageQuery.toPageRequest(Sort.unsorted());

        List<String> conditions = new ArrayList<>();
        parameters.keySet().forEach(name -> conditions.add("t.%s = :%s".formatted(name, name)));
        String where = " where " + String.join(" and ", conditions);

        List<TaskListItemResponse> rows = query(SELECT + where + orderBy(sort), TaskListItemResponse.class, parameters)
                .setFirstResult((int) page.getOffset())
                .setMaxResults(page.getPageSize())
                .getResultList();
        return PageableExecutionUtils.getPage(
                rows,
                page,
                () -> query("select count(t) from Task t" + where, Long.class, parameters)
                        .getSingleResult());
    }

    /** The validated sort picks one of three fixed expressions: client input never becomes part of the query text. */
    private static String orderBy(String sort) {
        String direction = sort.endsWith(",desc") ? "desc" : "asc";
        String expression = switch (sort.split(",")[0]) {
            case "dueDate" -> "t.dueDate %s nulls last".formatted(direction);
            case "priority" -> "case t.priority when LOW then 1 when MEDIUM then 2 else 3 end %s".formatted(direction);
            // Never null, and an explicit "nulls last" would keep PostgreSQL from using the index.
            case "createdAt" -> "t.createdAt %s".formatted(direction);
            default -> throw new IllegalArgumentException("Unsupported sort");
        };
        // The id breaks ties, so a task never shows up on two pages.
        return " order by %s, t.id %s".formatted(expression, direction);
    }

    private <T> TypedQuery<T> query(String jpql, Class<T> type, Map<String, Object> parameters) {
        TypedQuery<T> query = entityManager.createQuery(jpql, type);
        parameters.forEach(query::setParameter);
        return query;
    }

    private static void putIfPresent(Map<String, Object> parameters, String name, Object value) {
        if (value != null) {
            parameters.put(name, value);
        }
    }
}
