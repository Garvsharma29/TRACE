package com.versionx.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record AIAskRequest(
        @NotBlank(message = "Question is required")
        @Size(max = 4000, message = "Question must be at most 4000 characters")
        String question,
        @Size(max = 10, message = "Select no more than 10 files")
        List<@NotBlank @Size(max = 1000) String> filePaths
) {
}
