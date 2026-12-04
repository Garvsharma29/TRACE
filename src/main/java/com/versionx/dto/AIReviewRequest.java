package com.versionx.dto;

import jakarta.validation.constraints.Size;

public record AIReviewRequest(@Size(max = 36, message = "Commit ID must be at most 36 characters") String commitId) {
}
