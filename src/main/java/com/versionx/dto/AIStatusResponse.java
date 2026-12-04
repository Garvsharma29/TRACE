package com.versionx.dto;

public record AIStatusResponse(
        boolean enabled,
        boolean configured,
        String provider,
        String model,
        long successfulRequests,
        long promptTokens,
        long completionTokens
) {
}
