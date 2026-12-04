package com.versionx.dto;

public record BranchCheckoutResponse(String branchId, String name, String headCommitId, String status) {
}
