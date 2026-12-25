package com.nexxserve.nexxauth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** A new platform; the slug is derived from the name when omitted. */
public record CreatePlatformRequest(

        @NotBlank(message = "Platform name is required")
        @Size(max = 120, message = "Platform name must be at most 120 characters")
        String name,

        @Pattern(regexp = "^[a-z0-9]+(?:-[a-z0-9]+)*$",
                message = "Slug may only contain lowercase letters, digits and single hyphens")
        @Size(max = 100, message = "Slug must be at most 100 characters")
        String slug
) {
}
