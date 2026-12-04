package com.versionx.dto;

import java.time.Instant;

public record CommitSummaryResponse(
        String commitId,
        String message,
        String author,
        Instant createdAt,
        String snapshotHash,
        long fileCount,
        String firstParentCommitId,
        String secondParentCommitId
) {
}
