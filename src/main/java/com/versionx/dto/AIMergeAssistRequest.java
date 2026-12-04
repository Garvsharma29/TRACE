package com.versionx.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AIMergeAssistRequest(
        @NotBlank(message = "Branch ID is required")
        @Size(max = 36, message = "Branch ID must be at most 36 characters")
        String branchId,
        @NotBlank(message = "Conflict path is required")
        @Size(max = 1000, message = "Conflict path must be at most 1000 characters")
        String path
) {
}
