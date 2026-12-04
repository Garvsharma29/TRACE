package com.versionx.controller;

import com.versionx.dto.AIAskRequest;
import com.versionx.dto.AICommitMessageRequest;
import com.versionx.dto.AICommitMessageResponse;
import com.versionx.dto.AIExplainRequest;
import com.versionx.dto.AIMergeAssistRequest;
import com.versionx.dto.AIMergeAssistResponse;
import com.versionx.dto.AIReviewRequest;
import com.versionx.dto.AIReviewResponse;
import com.versionx.dto.AIStatusResponse;
import com.versionx.dto.AITextResponse;
import com.versionx.service.AIOrchestrationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class AIController {

    private final AIOrchestrationService aiService;

    public AIController(AIOrchestrationService aiService) {
        this.aiService = aiService;
    }

    @GetMapping("/ai/status")
    public AIStatusResponse status() {
        return aiService.status();
    }

    @PostMapping("/projects/{projectId}/ai/commit-message")
    public AICommitMessageResponse suggestCommitMessage(
            @PathVariable Long projectId,
            @Valid @RequestBody AICommitMessageRequest request
    ) {
        return aiService.suggestCommitMessage(projectId, request);
    }

    @PostMapping("/projects/{projectId}/ai/review")
    public AIReviewResponse review(
            @PathVariable Long projectId,
            @Valid @RequestBody AIReviewRequest request
    ) {
        return aiService.review(projectId, request);
    }

    @PostMapping("/projects/{projectId}/ai/explain")
    public AITextResponse explain(
            @PathVariable Long projectId,
            @Valid @RequestBody AIExplainRequest request
    ) {
        return aiService.explain(projectId, request);
    }

    @PostMapping("/projects/{projectId}/ai/merge-assist")
    public AIMergeAssistResponse assistMerge(
            @PathVariable Long projectId,
            @Valid @RequestBody AIMergeAssistRequest request
    ) {
        return aiService.assistMerge(projectId, request);
    }

    @PostMapping("/projects/{projectId}/ai/ask")
    public AITextResponse ask(
            @PathVariable Long projectId,
            @Valid @RequestBody AIAskRequest request
    ) {
        return aiService.ask(projectId, request);
    }
}
