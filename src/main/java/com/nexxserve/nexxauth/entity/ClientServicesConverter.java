package com.nexxserve.nexxauth.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/** Stores a client's services as a comma-separated list ({@code USERS,WEBHOOKS}); unknown names are dropped. */
@Converter
public class ClientServicesConverter implements AttributeConverter<Set<ClientService>, String> {

    @Override
    public String convertToDatabaseColumn(Set<ClientService> services) {
        if (services == null || services.isEmpty()) {
            return "";
        }
        return EnumSet.copyOf(services).stream().map(Enum::name).collect(Collectors.joining(","));
    }

    @Override
    public Set<ClientService> convertToEntityAttribute(String stored) {
        Set<ClientService> services = EnumSet.noneOf(ClientService.class);
        if (stored == null || stored.isBlank()) {
            return services;
        }
        Arrays.stream(stored.split(","))
                .map(String::trim)
                .flatMap(name -> Arrays.stream(ClientService.values()).filter(s -> s.name().equals(name)))
                .forEach(services::add);
        return services;
    }
}
