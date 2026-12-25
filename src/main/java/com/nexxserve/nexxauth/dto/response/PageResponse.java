package com.nexxserve.nexxauth.dto.response;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.List;

/**
 * One page of a list that grows with use (users, sessions, payments,
 * notifications, webhook deliveries, logs). Pages count from 0. Small,
 * bounded lists (roles, fields, keys, clients, ...) are plain arrays.
 */
public record PageResponse<T>(List<T> content, PageInfo page) {

    /** Largest page a caller may ask for. */
    public static final int MAX_SIZE = 100;

    /** Where this page sits: its index and size, and how many items and pages there are in all. */
    public record PageInfo(int number, int size, long totalElements, int totalPages) {
    }

    public static <T> PageResponse<T> of(Page<T> page) {
        return new PageResponse<>(page.getContent(),
                new PageInfo(page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages()));
    }

    /** A request for page {@code page} of {@code size} items, kept within 0.. and 1..{@link #MAX_SIZE}. */
    public static PageRequest request(int page, int size, Sort sort) {
        return PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_SIZE), sort);
    }
}
