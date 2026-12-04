package com.versionx.dto;

public record AICommitMessageResponse(
        String suggestion,
        boolean conventional,
        String source,
        String model
) {
}
