package com.versionx.dto;

public record AIMergeAssistResponse(
        String source,
        String model,
        String path,
        String explanation,
        String baseSummary,
        String sourceSummary,
        String targetSummary,
        String proposedContent
) {
}
