package com.versionx.dto;

import java.util.List;

public record MergeResultResponse(
        String status,
        String pendingMergeId,
        String sourceBranchId,
        String targetBranchId,
        String baseCommitId,
        String mergeCommitId,
        List<MergeConflictResponse> conflicts
) {
}
