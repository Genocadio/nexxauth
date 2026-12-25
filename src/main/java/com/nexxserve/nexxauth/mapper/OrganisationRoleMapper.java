package com.nexxserve.nexxauth.mapper;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;
import com.nexxserve.nexxauth.dto.request.CreateOrganisationRoleRequest;
import com.nexxserve.nexxauth.dto.response.OrganisationRoleResponse;
import com.nexxserve.nexxauth.entity.OrganisationRole;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper
public interface OrganisationRoleMapper {

    @Mapping(target = "isDefault", source = "defaultRole")
    @Mapping(target = "allowedAuthMethods", expression = "java(splitMethods(role.getAllowedAuthMethods()))")
    OrganisationRoleResponse toResponse(OrganisationRole role);

    /** {@code isDefault} is applied by the service (null -> keep false). */
    @Mapping(target = "organisation", ignore = true)
    @Mapping(target = "defaultRole", ignore = true)
    @Mapping(target = "allowedAuthMethods", expression = "java(joinMethods(request.allowedAuthMethods()))")
    @Mapping(target = "requireMfa", expression = "java(Boolean.TRUE.equals(request.requireMfa()))")
    OrganisationRole toEntity(CreateOrganisationRoleRequest request);

    default Set<String> splitMethods(String methods) {
        if (methods == null || methods.isBlank()) return Set.of();
        return Arrays.stream(methods.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    default String joinMethods(Set<String> methods) {
        if (methods == null || methods.isEmpty()) return null;
        return String.join(",", methods);
    }
}
