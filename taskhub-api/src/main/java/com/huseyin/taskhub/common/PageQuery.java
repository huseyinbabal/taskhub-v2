package com.huseyin.taskhub.common;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/** The {@code page} and {@code size} query parameters of every list endpoint (SPEC § Session 2). */
public record PageQuery(
        // The upper bound keeps the row offset within an int.
        @Min(0) @Max(1_000_000) Integer page, @Min(1) Integer size) {

    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;

    public PageQuery {
        page = page == null ? 0 : page;
        size = size == null ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
    }

    public PageRequest toPageRequest(Sort sort) {
        return PageRequest.of(page, size, sort);
    }
}
