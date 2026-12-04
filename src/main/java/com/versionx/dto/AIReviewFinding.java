package com.versionx.dto;

public record AIReviewFinding(
        String severity,
        String filePath,
        Integer lineNumber,
        String evidence,
        String explanation,
        String suggestedImprovement
) {
}
