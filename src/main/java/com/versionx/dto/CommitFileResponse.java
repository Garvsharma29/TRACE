package com.versionx.dto;

public record CommitFileResponse(String path, String contentHash, long size) {
}
