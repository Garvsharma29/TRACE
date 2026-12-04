package com.versionx.dto;

import java.util.List;

public record CommitGraphResponse(
        String activeBranchId,
        List<BranchResponse> branches,
        List<CommitSummaryResponse> commits
) {
}
