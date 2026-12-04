package com.versionx.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record MergeRequest(
        @NotBlank(message = "Source branch ID is required")
        String sourceBranchId,
        @NotBlank(message = "Merge message is required")
        @Size(max = 500, message = "Merge message must be at most 500 characters")
        String message,
        @Size(max = 120, message = "Commit author must be at most 120 characters")
        String author
) {
}
