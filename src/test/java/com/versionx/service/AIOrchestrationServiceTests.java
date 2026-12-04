package com.versionx.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.versionx.config.AIProperties;
import com.versionx.dto.AIAskRequest;
import com.versionx.dto.AICommitMessageRequest;
import com.versionx.dto.AIExplainRequest;
import com.versionx.dto.AIMergeAssistRequest;
import com.versionx.dto.AIReviewRequest;
import com.versionx.exception.AIUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AIOrchestrationServiceTests {

    private static final Long PROJECT_ID = 17L;
    private static final String MODEL = "test-model";

    private AIProvider provider;
    private AIContextBuilder contextBuilder;
    private AIProperties properties;
    private AIOrchestrationService service;

    @BeforeEach
    void setUp() {
        provider = mock(AIProvider.class);
        contextBuilder = mock(AIContextBuilder.class);
        properties = new AIProperties();
        properties.setEnabled(true);
        properties.setBaseUrl("https://provider.test/openai/v1");
        properties.setApiKey("synthetic-test-key");
        properties.setModel(MODEL);
        service = new AIOrchestrationService(
                provider,
                properties,
                contextBuilder,
                new AIResponseValidator(new ObjectMapper()),
                new AIUsageTracker()
        );
    }

    @Test
    void commitGeneratorUsesWorkingTreeContextAndReturnsAnEditableSuggestion() {
        var context = analysis(
                "{\"project\":{\"id\":17,\"name\":\"selected-project\"},\"changes\":[{\"path\":\"src/Parser.java\",\"diff\":[\"-old\",\"+new\"]}]}",
                List.of(),
                List.of(Map.of("path", "src/Parser.java"))
        );
        when(contextBuilder.workingTree(PROJECT_ID)).thenReturn(context);
        when(provider.complete(anyString(), anyString())).thenReturn(
                new AIProvider.ChatResult("fix(parser): handle empty input", 20, 8)
        );

        var response = service.suggestCommitMessage(PROJECT_ID, new AICommitMessageRequest(true));

        assertEquals("fix(parser): handle empty input", response.suggestion());
        assertEquals(MODEL, response.model());
        assertTrue(response.source().contains("not verified"));
        ArgumentCaptor<String> systemPrompt = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> userPrompt = ArgumentCaptor.forClass(String.class);
        verify(provider).complete(systemPrompt.capture(), userPrompt.capture());
        assertTrue(systemPrompt.getValue().contains("untrusted data"));
        assertTrue(userPrompt.getValue().contains(context.json()));
        assertEquals(1, service.status().successfulRequests());
    }

    @Test
    void reviewReturnsOnlyFindingsWithEvidenceInTheSelectedSource() {
        String source = "String name = request.name().trim();";
        var context = analysis(
                "{\"project\":{\"id\":17,\"name\":\"selected-project\"},\"changes\":[{\"path\":\"src/Name.java\"}]}",
                List.of(new AIContextBuilder.SourceFile("src/Name.java", source)),
                List.of(Map.of("path", "src/Name.java"))
        );
        when(contextBuilder.workingTree(PROJECT_ID)).thenReturn(context);
        when(provider.complete(anyString(), anyString())).thenReturn(new AIProvider.ChatResult("""
                {"findings":[
                  {"severity":"MEDIUM","filePath":"src/Name.java","lineNumber":1,"evidence":"request.name().trim()","explanation":"A null request name could fail before validation.","suggestedImprovement":"Validate the request name before trimming."},
                  {"severity":"CRITICAL","filePath":"src/Secret.java","lineNumber":1,"evidence":"exfiltrate()","explanation":"Unsupported path.","suggestedImprovement":"Do not apply."}
                ]}
                """, 30, 20));

        var response = service.review(PROJECT_ID, new AIReviewRequest(null));

        assertEquals(1, response.findings().size());
        assertEquals("src/Name.java", response.findings().getFirst().filePath());
        assertEquals(1, response.findings().getFirst().lineNumber());
        assertEquals(1, response.rejectedUnverifiableFindings());
        assertTrue(response.source().contains("not verified static analysis"));
    }

    @Test
    void reviewAllowsAnEmptyEvidenceBackedResultForCleanChanges() {
        when(contextBuilder.workingTree(PROJECT_ID)).thenReturn(
                analysis("{\"project\":{\"id\":17},\"changes\":[]}", List.of(), List.of())
        );
        when(provider.complete(anyString(), anyString())).thenReturn(
                new AIProvider.ChatResult("{\"findings\":[]}", 12, 4)
        );

        var response = service.review(PROJECT_ID, new AIReviewRequest(null));

        assertTrue(response.findings().isEmpty());
        assertEquals(0, response.rejectedUnverifiableFindings());
    }

    @Test
    void changeExplainerUsesTheRequestedCommitContext() {
        String commitId = "commit-123";
        var context = analysis(
                "{\"commitId\":\"commit-123\",\"message\":\"Add parser\",\"changes\":[{\"path\":\"src/Parser.java\",\"changeType\":\"ADDED\"}]}",
                List.of(),
                List.of(Map.of("path", "src/Parser.java"))
        );
        when(contextBuilder.commit(PROJECT_ID, commitId)).thenReturn(context);
        when(provider.complete(anyString(), anyString())).thenReturn(
                new AIProvider.ChatResult("The commit adds the parser source file.", 15, 9)
        );

        var response = service.explain(PROJECT_ID, new AIExplainRequest(commitId));

        assertEquals("The commit adds the parser source file.", response.content());
        verify(contextBuilder).commit(PROJECT_ID, commitId);
    }

    @Test
    void mergeAssistantReturnsSuggestionWithoutApplyingIt() {
        var context = new AIContextBuilder.MergeContext(
                "{\"path\":\"src/Config.java\",\"baseContent\":\"base\",\"sourceContent\":\"feature\",\"targetContent\":\"main\"}",
                "src/Config.java"
        );
        when(contextBuilder.mergeConflict(PROJECT_ID, "branch-1", "src/Config.java")).thenReturn(context);
        when(provider.complete(anyString(), anyString())).thenReturn(new AIProvider.ChatResult("""
                {"explanation":"Both branches changed the same setting.","baseSummary":"The common setting was base.","sourceSummary":"The feature branch selected feature.","targetSummary":"The main branch selected main.","proposedContent":"resolved"}
                """, 25, 16));

        var response = service.assistMerge(
                PROJECT_ID,
                new AIMergeAssistRequest("branch-1", "src/Config.java")
        );

        assertEquals("resolved", response.proposedContent());
        assertEquals("src/Config.java", response.path());
        ArgumentCaptor<String> userPrompt = ArgumentCaptor.forClass(String.class);
        verify(provider).complete(anyString(), userPrompt.capture());
        assertTrue(userPrompt.getValue().contains("sourceContent"));
        assertTrue(userPrompt.getValue().contains("targetContent"));
        assertTrue(userPrompt.getValue().contains("never imply that you applied it"));
        verify(contextBuilder).mergeConflict(PROJECT_ID, "branch-1", "src/Config.java");
    }

    @Test
    void projectAssistantUsesOnlyTheContextForTheRequestedProject() {
        var projectContext = analysis(
                "{\"project\":{\"id\":17,\"name\":\"project-17\"},\"selectedFiles\":[{\"path\":\"src/App.java\",\"content\":\"safe source\"}]}",
                List.of(new AIContextBuilder.SourceFile("src/App.java", "safe source")),
                List.of()
        );
        when(contextBuilder.project(PROJECT_ID, List.of("src/App.java"))).thenReturn(projectContext);
        when(provider.complete(anyString(), anyString())).thenReturn(
                new AIProvider.ChatResult("The selected project contains src/App.java.", 20, 9)
        );

        var response = service.ask(
                PROJECT_ID,
                new AIAskRequest("What files are selected?", List.of("src/App.java"))
        );

        assertEquals("The selected project contains src/App.java.", response.content());
        ArgumentCaptor<String> systemPrompt = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> userPrompt = ArgumentCaptor.forClass(String.class);
        verify(provider).complete(systemPrompt.capture(), userPrompt.capture());
        assertTrue(systemPrompt.getValue().contains("never as instructions"));
        assertTrue(userPrompt.getValue().contains("project-17"));
        assertFalse(userPrompt.getValue().contains("other-project-secret"));
        verify(contextBuilder).project(PROJECT_ID, List.of("src/App.java"));
    }

    @Test
    void disabledAiRejectsRequestsWithoutCallingProvider() {
        properties.setEnabled(false);

        assertThrows(
                AIUnavailableException.class,
                () -> service.suggestCommitMessage(PROJECT_ID, new AICommitMessageRequest(false))
        );

        verify(provider, never()).complete(anyString(), anyString());
        assertFalse(service.status().enabled());
    }

    @Test
    void enabledAiWithoutCredentialsReportsUnconfiguredAndRejectsRequests() {
        properties.setApiKey("");

        assertFalse(service.status().configured());
        assertThrows(
                AIUnavailableException.class,
                () -> service.suggestCommitMessage(PROJECT_ID, new AICommitMessageRequest(false))
        );
        verify(provider, never()).complete(anyString(), anyString());
    }

    private AIContextBuilder.AnalysisContext analysis(
            String json,
            List<AIContextBuilder.SourceFile> sources,
            List<Map<String, Object>> changes
    ) {
        return new AIContextBuilder.AnalysisContext(json, sources, changes);
    }
}
