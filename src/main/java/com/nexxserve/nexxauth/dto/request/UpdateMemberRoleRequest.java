package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.entity.Role;
import jakarta.validation.constraints.NotNull;

public record UpdateMemberRoleRequest(@NotNull(message = "Role is required") Role role) {
}
