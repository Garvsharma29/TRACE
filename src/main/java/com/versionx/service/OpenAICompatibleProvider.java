package com.versionx.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.versionx.config.AIProperties;
import com.versionx.exception.AIProviderException;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;

public class OpenAICompatibleProvider implements AIProvider {

    private final RestClient restClient;
    private final AIProperties properties;
    private final String completionUri;

    public OpenAICompatibleProvider(RestClient restClient, AIProperties properties) {
        this.properties = properties;
        this.restClient = restClient;
        this.completionUri = completionUri(properties.getBaseUrl());
    }

    @Override
    public ChatResult complete(String systemPrompt, String userPrompt) {
        if (!properties.isEnabled() || !properties.isConfigured()) {
            throw new AIProviderException("The AI provider is not configured");
        }

        try {
            JsonNode response = restClient.post()
                    .uri(completionUri)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .body(Map.of(
                            "model", properties.getModel(),
                            "temperature", 0.2,
                            "max_tokens", 1600,
                            "messages", List.of(
                                    Map.of("role", "system", "content", systemPrompt),
                                    Map.of("role", "user", "content", userPrompt)
                            )
                    ))
                    .retrieve()
                    .body(JsonNode.class);
            JsonNode content = response == null ? null : response.path("choices").path(0).path("message").path("content");
            if (content == null || !content.isTextual() || content.asText().isBlank()) {
                throw new AIProviderException("The AI provider returned an empty or unsupported response");
            }
            JsonNode usage = response.path("usage");
            return new ChatResult(
                    content.asText(),
                    Math.max(0, usage.path("prompt_tokens").asLong(0)),
                    Math.max(0, usage.path("completion_tokens").asLong(0))
            );
        } catch (RestClientException exception) {
            throw new AIProviderException("The configured AI provider request failed", exception);
        }
    }

    private String completionUri(String baseUrl) {
        String normalized = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        if (normalized.isBlank()) return "";
        return normalized.endsWith("/v1")
                ? normalized + "/chat/completions"
                : normalized + "/v1/chat/completions";
    }
}
