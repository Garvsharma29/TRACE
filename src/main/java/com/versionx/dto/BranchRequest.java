package com.versionx.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record BranchRequest(
        @NotBlank(message = "Branch name is required")
        @Size(max = 120, message = "Branch name must be at most 120 characters")
        @Pattern(
                regexp = "[A-Za-z0-9][A-Za-z0-9._/-]*",
                message = "Branch name may contain letters, numbers, dot, underscore, slash, and hyphen"
        )
        String name
) {
}
