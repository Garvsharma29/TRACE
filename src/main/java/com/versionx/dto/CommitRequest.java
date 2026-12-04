package com.versionx.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CommitRequest(
        @NotBlank(message = "Commit message is required")
        @Size(max = 500, message = "Commit message must be at most 500 characters")
        String message,
        @Size(max = 120, message = "Commit author must be at most 120 characters")
        String author
) {
}
