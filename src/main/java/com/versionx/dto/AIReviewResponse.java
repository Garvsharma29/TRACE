package com.versionx.dto;

import java.util.List;

public record AIReviewResponse(
        String source,
        String model,
        List<AIReviewFinding> findings,
        int rejectedUnverifiableFindings
) {
}
