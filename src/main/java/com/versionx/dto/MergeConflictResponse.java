package com.versionx.dto;

public record MergeConflictResponse(
        String path,
        String conflictType,
        String baseContent,
        String sourceContent,
        String targetContent,
        boolean binary,
        boolean resolved,
        String resolutionStrategy
) {
}
