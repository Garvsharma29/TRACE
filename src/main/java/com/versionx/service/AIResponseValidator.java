package com.versionx.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.versionx.dto.AIReviewFinding;
import com.versionx.exception.AIProviderException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Component
public class AIResponseValidator {

    private static final Set<String> SEVERITIES = Set.of("CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO");
    private static final int MAX_FIELD_LENGTH = 4000;

    private final ObjectMapper objectMapper;

    public AIResponseValidator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public List<AIReviewFinding> validateReview(
            String response,
            List<AIContextBuilder.SourceFile> sources
    ) {
        JsonNode root = parseJson(response);
        JsonNode findingsNode = root.path("findings");
        if (!findingsNode.isArray()) {
            throw new AIProviderException("The AI provider returned a review without a findings array");
        }
        List<AIReviewFinding> findings = new ArrayList<>();
        for (JsonNode node : findingsNode) {
            String severity = text(node, "severity");
            String path = text(node, "filePath");
            String evidence = text(node, "evidence");
            String explanation = text(node, "explanation");
            String improvement = text(node, "suggestedImprovement");
            Integer requestedLineNumber = node.path("lineNumber").isIntegralNumber()
                    ? node.path("lineNumber").intValue() : null;
            AIContextBuilder.SourceFile source = sources.stream()
                    .filter(item -> item.path().equals(path))
                    .findFirst()
                    .orElse(null);
            if (!SEVERITIES.contains(severity)
                    || source == null
                    || evidence == null
                    || explanation == null
                    || improvement == null) {
                continue;
            }
            EvidenceLocation verified = verifyEvidence(source.content(), evidence, requestedLineNumber);
            if (!verified.valid()) continue;
            findings.add(new AIReviewFinding(
                    severity,
                    path,
                    verified.lineNumber(),
                    limit(evidence),
                    limit(explanation),
                    limit(improvement)
            ));
        }
        return List.copyOf(findings);
    }

    public int reviewFindingCount(String response) {
        JsonNode root = parseJson(response);
        JsonNode findings = root.path("findings");
        if (!findings.isArray()) {
            throw new AIProviderException("The AI provider returned a review without a findings array");
        }
        return findings.size();
    }

    public String validateCommitMessage(String response, boolean conventional) {
        String suggestion = response == null ? "" : response.trim();
        suggestion = suggestion.replaceAll("^```(?:text)?\\s*", "").replaceAll("\\s*```$", "").trim();
        if (suggestion.length() >= 2
                && ((suggestion.startsWith("\"") && suggestion.endsWith("\""))
                || (suggestion.startsWith("'") && suggestion.endsWith("'")))) {
            suggestion = suggestion.substring(1, suggestion.length() - 1).trim();
        }
        if (suggestion.isBlank() || suggestion.length() > 500 || suggestion.contains("\n")) {
            throw new AIProviderException("The AI provider did not return one concise commit message");
        }
        if (conventional && !suggestion.matches(
                "(?i)^(feat|fix|docs|style|refactor|perf|test|build|ci|chore|revert)(\\([^)]+\\))?!?: .+"
        )) {
            throw new AIProviderException("The AI provider returned a message outside the requested conventional format");
        }
        return suggestion;
    }

    public JsonNode parseJson(String response) {
        String json = response == null ? "" : response.trim();
        json = json.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "").trim();
        try {
            JsonNode root = objectMapper.readTree(json);
            if (root == null || !root.isObject()) {
                throw new AIProviderException("The AI provider returned malformed structured output");
            }
            return root;
        } catch (AIProviderException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new AIProviderException("The AI provider returned malformed structured output", exception);
        }
    }

    public String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isTextual()) return null;
        String text = value.asText().trim();
        return text.isBlank() || text.length() > MAX_FIELD_LENGTH ? null : text;
    }

    private EvidenceLocation verifyEvidence(String content, String evidence, Integer lineNumber) {
        String[] lines = content.split("\\R", -1);
        String normalizedEvidence = normalizeWhitespace(evidence);
        if (lineNumber != null) {
            boolean matches = lineNumber >= 1 && lineNumber <= lines.length
                    && normalizeWhitespace(lines[lineNumber - 1]).contains(normalizedEvidence);
            return new EvidenceLocation(matches, matches ? lineNumber : null);
        }
        Integer match = null;
        for (int index = 0; index < lines.length; index++) {
            if (normalizeWhitespace(lines[index]).contains(normalizedEvidence)) {
                if (match != null) return new EvidenceLocation(true, null);
                match = index + 1;
            }
        }
        return new EvidenceLocation(match != null, match);
    }

    private String normalizeWhitespace(String value) {
        return value.trim().replaceAll("\\s+", " ");
    }

    private String limit(String value) {
        return value.length() <= MAX_FIELD_LENGTH ? value : value.substring(0, MAX_FIELD_LENGTH);
    }

    private record EvidenceLocation(boolean valid, Integer lineNumber) {
    }
}
