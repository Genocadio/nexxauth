package com.nexxserve.nexxauth.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/** Stores an endpoint's event groups as a comma-separated list ({@code USERS,PAYMENTS}); unknown names are dropped. */
@Converter
public class WebhookEventGroupsConverter implements AttributeConverter<Set<WebhookEventGroup>, String> {

    @Override
    public String convertToDatabaseColumn(Set<WebhookEventGroup> groups) {
        if (groups == null || groups.isEmpty()) {
            return "";
        }
        return EnumSet.copyOf(groups).stream().map(Enum::name).collect(Collectors.joining(","));
    }

    @Override
    public Set<WebhookEventGroup> convertToEntityAttribute(String stored) {
        Set<WebhookEventGroup> groups = EnumSet.noneOf(WebhookEventGroup.class);
        if (stored == null || stored.isBlank()) {
            return groups;
        }
        Arrays.stream(stored.split(","))
                .map(String::trim)
                .flatMap(name -> Arrays.stream(WebhookEventGroup.values()).filter(s -> s.name().equals(name)))
                .forEach(groups::add);
        return groups;
    }
}
