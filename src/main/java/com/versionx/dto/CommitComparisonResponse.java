package com.versionx.dto;

import java.util.List;

public record CommitComparisonResponse(
        String fromCommitId,
        String toCommitId,
        List<FileDifferenceResponse> files
) {
}
