package com.versionx.service;

public interface AIProvider {

    ChatResult complete(String systemPrompt, String userPrompt);

    record ChatResult(String content, long promptTokens, long completionTokens) {
    }
}
