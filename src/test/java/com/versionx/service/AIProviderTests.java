package com.versionx.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.versionx.config.AIProperties;
import com.versionx.exception.AIProviderException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.http.HttpMethod.POST;
import com.sun.net.httpserver.HttpServer;
import org.springframework.http.client.JdkClientHttpRequestFactory;

class AIProviderTests {

    @Test
    void openAICompatibleProviderSendsConfiguredChatCompletionRequest() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://provider.test/v1/chat/completions"))
                .andExpect(method(POST))
                .andExpect(header("Authorization", "Bearer synthetic-test-key"))
                .andExpect(content().json("""
                        {
                          "model": "test-model",
                          "messages": [
                            {"role":"system","content":"system prompt"},
                            {"role":"user","content":"context prompt"}
                          ]
                        }
                        """, false))
                .andRespond(withSuccess("""
                        {
                          "choices":[{"message":{"content":"A real provider response"}}],
                          "usage":{"prompt_tokens":12,"completion_tokens":7}
                        }
                        """, MediaType.APPLICATION_JSON));

        AIProperties properties = configuredProperties();
        OpenAICompatibleProvider provider = new OpenAICompatibleProvider(builder.build(), properties);
        AIProvider.ChatResult result = provider.complete("system prompt", "context prompt");

        assertEquals("A real provider response", result.content());
        assertEquals(12, result.promptTokens());
        assertEquals(7, result.completionTokens());
        server.verify();
    }

    @Test
    void reviewValidatorAcceptsOnlyFindingWithMatchingSourceEvidenceAndLine() {
        AIResponseValidator validator = new AIResponseValidator(new ObjectMapper());
        String response = """
                {"findings":[
                  {
                    "severity":"HIGH",
                    "filePath":"src/App.java",
                    "lineNumber":2,
                    "evidence":"danger();",
                    "explanation":"Potentially unsafe call.",
                    "suggestedImprovement":"Validate the argument first."
                  },
                  {
                    "severity":"CRITICAL",
                    "filePath":"src/Missing.java",
                    "lineNumber":1,
                    "evidence":"secret",
                    "explanation":"Unsupported path.",
                    "suggestedImprovement":"Change it."
                  },
                  {
                    "severity":"LOW",
                    "filePath":"src/App.java",
                    "lineNumber":1,
                    "evidence":"danger();",
                    "explanation":"Wrong line.",
                    "suggestedImprovement":"Change it."
                  }
                ]}
                """;

        var findings = validator.validateReview(response, List.of(
                new AIContextBuilder.SourceFile("src/App.java", "void run() {\n    danger();\n}")
        ));

        assertEquals(1, findings.size());
        assertEquals("HIGH", findings.getFirst().severity());
        assertEquals(2, findings.getFirst().lineNumber());
    }

    @Test
    void commitMessageValidatorRejectsNonConventionalOutputWhenRequested() {
        AIResponseValidator validator = new AIResponseValidator(new ObjectMapper());
        assertThrows(AIProviderException.class, () -> validator.validateCommitMessage("Updated some files", true));
    }

    @Test
    void providerMapsCommonHttpFailuresToSafeMessages() {
        for (HttpStatus status : List.of(
                HttpStatus.BAD_REQUEST,
                HttpStatus.UNAUTHORIZED,
                HttpStatus.TOO_MANY_REQUESTS,
                HttpStatus.INTERNAL_SERVER_ERROR
        )) {
            RestClient.Builder builder = RestClient.builder();
            MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
            server.expect(requestTo("https://provider.test/v1/chat/completions"))
                    .andRespond(withStatus(status)
                            .contentType(MediaType.APPLICATION_JSON)
                            .body("{\"error\":\"synthetic-secret-provider-detail\"}"));

            AIProviderException exception = assertThrows(
                    AIProviderException.class,
                    () -> new OpenAICompatibleProvider(builder.build(), configuredProperties())
                            .complete("system", "user")
            );

            assertEquals("The configured AI provider request failed", exception.getMessage());
            assertFalse(exception.getMessage().contains("synthetic-test-key"));
            assertFalse(exception.getMessage().contains("synthetic-secret-provider-detail"));
            server.verify();
        }
    }

    @Test
    void providerRejectsMalformedAndEmptyModelResponses() {
        assertProviderResponseRejected("not-json", "The configured AI provider request failed");
        assertProviderResponseRejected(
                "{\"choices\":[{\"message\":{\"content\":\"  \"}}]}",
                "The AI provider returned an empty or unsupported response"
        );
    }

    @Test
    void providerHandlesUnavailableEndpointWithoutExposingCredentials() {
        AIProperties properties = configuredProperties();
        properties.setBaseUrl("http://127.0.0.1:1/v1");
        AIProviderException exception = assertThrows(
                AIProviderException.class,
                () -> new OpenAICompatibleProvider(RestClient.builder().build(), properties)
                        .complete("system", "user")
        );

        assertEquals("The configured AI provider request failed", exception.getMessage());
        assertFalse(exception.toString().contains("synthetic-test-key"));
    }

    @Test
    void providerConvertsRequestTimeoutToSafeFailure() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var executor = Executors.newSingleThreadExecutor();
        server.setExecutor(executor);
        server.createContext("/v1/chat/completions", exchange -> {
            try {
                Thread.sleep(1_000);
                byte[] response = """
                        {"choices":[{"message":{"content":"late response"}}]}
                        """.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        server.start();

        try {
            HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(200)).build();
            JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
            requestFactory.setReadTimeout(Duration.ofMillis(100));
            RestClient client = RestClient.builder().requestFactory(requestFactory).build();
            AIProperties properties = configuredProperties();
            properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");

            AIProviderException exception = assertThrows(
                    AIProviderException.class,
                    () -> new OpenAICompatibleProvider(client, properties).complete("system", "user")
            );

            assertEquals("The configured AI provider request failed", exception.getMessage());
            assertFalse(exception.toString().contains("synthetic-test-key"));
        } finally {
            server.stop(0);
            executor.shutdownNow();
        }
    }

    private void assertProviderResponseRejected(String body, String expectedMessage) {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://provider.test/v1/chat/completions"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        AIProviderException exception = assertThrows(
                AIProviderException.class,
                () -> new OpenAICompatibleProvider(builder.build(), configuredProperties())
                        .complete("system", "user")
        );
        assertEquals(expectedMessage, exception.getMessage());
        server.verify();
    }

    private AIProperties configuredProperties() {
        AIProperties properties = new AIProperties();
        properties.setEnabled(true);
        properties.setBaseUrl("https://provider.test/v1/");
        properties.setApiKey("synthetic-test-key");
        properties.setModel("test-model");
        return properties;
    }
}
