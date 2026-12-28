package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.WebhookEventGroup;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Every webhook event and what its {@code data} holds. Each body is
 * {@code {"version", "id", "event", "createdAt", "data"}}; {@code version}
 * changes only when a shape changes in a way that could break a receiver.
 */
public record WebhookEventsResponse(int version, List<Event> events) {

    /** One event: its name, group (what endpoints subscribe to), meaning and data fields. */
    public record Event(String event, @Nullable WebhookEventGroup group, String description, List<Field> data) {
    }

    /** A field of {@code data}: its name, JSON type, and whether it can be null or absent. */
    public record Field(String name, String type, boolean optional, String description) {
    }
}
