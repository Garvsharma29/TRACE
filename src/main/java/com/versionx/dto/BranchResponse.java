package com.versionx.dto;

import com.versionx.entity.Branch;

import java.time.Instant;

public record BranchResponse(
        String branchId,
        String name,
        String headCommitId,
        boolean defaultBranch,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {

    public static BranchResponse from(Branch branch, String activeBranchId) {
        return new BranchResponse(
                branch.getBranchId(),
                branch.getName(),
                branch.getHeadCommit() == null ? null : branch.getHeadCommit().getCommitId(),
                branch.isDefaultBranch(),
                branch.getBranchId().equals(activeBranchId),
                branch.getCreatedAt(),
                branch.getUpdatedAt()
        );
    }
}
