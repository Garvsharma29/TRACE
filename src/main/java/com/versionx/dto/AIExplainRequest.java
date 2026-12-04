package com.versionx.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AIExplainRequest(
        @NotBlank(message = "Commit ID is required")
        @Size(max = 36, message = "Commit ID must be at most 36 characters")
        String commitId
) {
}
