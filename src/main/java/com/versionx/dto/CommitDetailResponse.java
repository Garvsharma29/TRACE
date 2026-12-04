package com.versionx.dto;

import java.time.Instant;
import java.util.List;

public record CommitDetailResponse(
        String commitId,
        String message,
        String author,
        Instant createdAt,
        String snapshotHash,
        String firstParentCommitId,
        String secondParentCommitId,
        List<CommitFileResponse> files
) {
}
