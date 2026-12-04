package com.versionx.dto;

import java.util.List;

public record FileDifferenceResponse(
        String path,
        FileChangeType changeType,
        String fromHash,
        String toHash,
        List<String> diff
) {
}
