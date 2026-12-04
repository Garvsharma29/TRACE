package com.versionx.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ConflictResolutionRequest(
        @NotBlank(message = "File path is required")
        @Size(max = 1000, message = "File path must be at most 1000 characters")
        String path,
        @NotBlank(message = "Resolution strategy is required")
        String strategy,
        String content
) {
}
