package com.versionx.dto;

import java.util.List;

public record PendingMergeResponse(
        boolean pending,
        String pendingMergeId,
        String sourceBranchId,
        String targetBranchId,
        String baseCommitId,
        int unresolvedCount,
        List<MergeConflictResponse> conflicts
) {
}
