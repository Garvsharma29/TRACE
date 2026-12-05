package com.versionx.versionx;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.versionx.dto.CommitRequest;
import com.versionx.dto.ProjectFileRequest;
import com.versionx.dto.ProjectRequest;
import com.versionx.repository.ProjectRepository;
import com.versionx.repository.PendingMergeRepository;
import com.versionx.repository.SnapshotFileRepository;
import com.versionx.repository.VersionCommitRepository;
import com.versionx.service.ProjectService;
import com.versionx.service.CommitService;
import com.versionx.service.AIContextBuilder;
import com.versionx.service.SnapshotStorageService;
import com.versionx.service.WorkspaceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class TraceApplicationTests {

    @LocalServerPort
    private int port;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TestRestTemplate testRestTemplate;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private VersionCommitRepository versionCommitRepository;

    @Autowired
    private SnapshotFileRepository snapshotFileRepository;

    @Autowired
    private PendingMergeRepository pendingMergeRepository;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private CommitService commitService;

    @Autowired
    private AIContextBuilder aiContextBuilder;

    @Autowired
    private WorkspaceService workspaceService;

    @Autowired
    private SnapshotStorageService snapshotStorageService;

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${spring.h2.console.enabled}")
    private boolean h2ConsoleEnabled;

    @BeforeEach
    void clearProjects() throws Exception {
        for (var project : projectRepository.findAll()) projectService.delete(project.getId());
        removeOrphanedTestData(Path.of("target", "trace-test-workspace", "projects"), false);
        removeOrphanedTestData(Path.of("target", "trace-test-storage", "projects"), true);
    }

    private void removeOrphanedTestData(Path projectsDirectory, boolean snapshots) throws Exception {
        if (!Files.isDirectory(projectsDirectory)) return;
        try (var directories = Files.list(projectsDirectory)) {
            for (Path directory : directories.filter(Files::isDirectory).toList()) {
                try {
                    Long projectId = Long.valueOf(directory.getFileName().toString());
                    if (snapshots) snapshotStorageService.removeProjectSnapshots(projectId);
                    else workspaceService.removeProjectWorkspace(projectId);
                } catch (NumberFormatException ignored) {
                    throw new IllegalStateException("Unexpected non-project directory in test storage: " + directory);
                }
            }
        }
    }

    @Test
    void healthEndpointReportsUp() throws Exception {
        ResponseEntity<String> response = testRestTemplate.getForEntity(
                "http://localhost:" + port + "/api/health",
                String.class
        );
        org.junit.jupiter.api.Assertions.assertEquals(HttpStatus.OK, response.getStatusCode());
        org.junit.jupiter.api.Assertions.assertNotNull(response.getBody());
        org.junit.jupiter.api.Assertions.assertTrue(response.getBody().contains("\"status\":\"UP\""));
    }

    @Test
    void dashboardAndApisAreAvailableWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("index.html"));
        mockMvc.perform(get("/api/projects"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/ai/status"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/projects")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Local project\",\"description\":\"created without an account\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/login.html"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isNotFound());
    }

    @Test
    void aiIsDisabledByDefaultWithoutAffectingCoreEndpoints() throws Exception {
        String projectId = createProject("AI disabled checks");
        mockMvc.perform(get("/api/ai/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.configured").value(false));

        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(post("/api/projects/{projectId}/ai/commit-message", projectId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"conventional":true}
                                """))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value(containsString("AI assistance is disabled")));
    }

    @Test
    void aiWorkingTreeContextUsesRealWorkspaceAndCommitSnapshotChanges() {
        var project = projectService.create(new ProjectRequest("AI context project", "Test actual context"));
        workspaceService.create(project.id(), new ProjectFileRequest(
                "src/Example.java", "class Example { String value = \"before\"; }"
        ));
        commitService.create(project.id(), new CommitRequest("Add example", null));
        workspaceService.update(project.id(), "src/Example.java", new ProjectFileRequest(
                "src/Example.java", "class Example { String value = \"after\"; }"
        ));

        AIContextBuilder.AnalysisContext context = aiContextBuilder.workingTree(project.id());

        org.junit.jupiter.api.Assertions.assertTrue(context.json().contains("\"changeType\":\"MODIFIED\""));
        org.junit.jupiter.api.Assertions.assertTrue(context.json().contains("class Example"));
        org.junit.jupiter.api.Assertions.assertTrue(context.json().contains("\"path\":\"src/Example.java\""));
    }

    @Test
    void projectAssistantContextDoesNotIncludeFilesFromAnotherProject() {
        var selectedProject = projectService.create(new ProjectRequest("Selected project", "Selected context"));
        var otherProject = projectService.create(new ProjectRequest("Other project", "Must remain private"));
        workspaceService.create(selectedProject.id(), new ProjectFileRequest(
                "src/Selected.java", "class Selected { String marker = \"selected-only\"; }"
        ));
        workspaceService.create(otherProject.id(), new ProjectFileRequest(
                "src/Other.java", "class Other { String marker = \"other-project-secret\"; }"
        ));

        var selectedContext = aiContextBuilder.project(selectedProject.id(), List.of("src/Selected.java"));

        org.junit.jupiter.api.Assertions.assertTrue(selectedContext.json().contains("selected-only"));
        org.junit.jupiter.api.Assertions.assertTrue(selectedContext.json().contains("src/Selected.java"));
        org.junit.jupiter.api.Assertions.assertFalse(selectedContext.json().contains("other-project-secret"));
        org.junit.jupiter.api.Assertions.assertFalse(selectedContext.json().contains("src/Other.java"));
    }

    @Test
    void h2ConsoleIsDisabledByDefault() {
        org.junit.jupiter.api.Assertions.assertFalse(h2ConsoleEnabled);
        ResponseEntity<String> response = testRestTemplate.getForEntity(
                "http://localhost:" + port + "/h2-console",
                String.class
        );
        org.junit.jupiter.api.Assertions.assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    @Test
    void projectCrudEndpointsWork() throws Exception {
        String created = mockMvc.perform(post("/api/projects")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":" Campus Portal ","description":"Student services"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/api/projects/")))
                .andExpect(jsonPath("$.name").value("Campus Portal"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();
        JsonNode project = objectMapper.readTree(created);
        String projectId = project.get("id").asText();

        mockMvc.perform(get("/api/projects"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(project.get("id").asLong()));

        mockMvc.perform(get("/api/projects/{projectId}", projectId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("Student services"));

        mockMvc.perform(put("/api/projects/{projectId}", projectId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Campus Portal v2","description":"Updated"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Campus Portal v2"));

        mockMvc.perform(delete("/api/projects/{projectId}", projectId))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/projects/{projectId}", projectId))
                .andExpect(status().isNotFound());
    }

    @Test
    void invalidAndDuplicateProjectRequestsReturnClientErrors() throws Exception {
        mockMvc.perform(post("/api/projects")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"  ","description":"Invalid"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Project name is required"));

        String request = """
                {"name":"Trace","description":"First"}
                """;
        mockMvc.perform(post("/api/projects").contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/projects").contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("already exists")));
    }

    @Test
    void staticFrontendIsServed() throws Exception {
        ResponseEntity<String> response = testRestTemplate.getForEntity(
                "http://localhost:" + port + "/",
                String.class
        );
        org.junit.jupiter.api.Assertions.assertEquals(HttpStatus.OK, response.getStatusCode());
        org.junit.jupiter.api.Assertions.assertNotNull(response.getHeaders().getContentType());
        org.junit.jupiter.api.Assertions.assertTrue(
                response.getHeaders().getContentType().isCompatibleWith(MediaType.TEXT_HTML)
        );
        org.junit.jupiter.api.Assertions.assertTrue(response.getBody().contains("Trace"));
        org.junit.jupiter.api.Assertions.assertTrue(response.getBody().contains("/app.js"));
        org.junit.jupiter.api.Assertions.assertTrue(response.getBody().contains("AI Workspace"));
        org.junit.jupiter.api.Assertions.assertTrue(response.getBody().contains("Contextual suggestions grounded in project data"));
        org.junit.jupiter.api.Assertions.assertTrue(response.getBody().contains("id=\"app-shell\""));

        ResponseEntity<String> index = testRestTemplate.getForEntity(
                "http://localhost:" + port + "/index.html",
                String.class
        );
        org.junit.jupiter.api.Assertions.assertEquals(HttpStatus.OK, index.getStatusCode());
        org.junit.jupiter.api.Assertions.assertTrue(index.getBody().contains("id=\"app-shell\""));

        ResponseEntity<String> script = testRestTemplate.getForEntity(
                "http://localhost:" + port + "/app.js",
                String.class
        );
        org.junit.jupiter.api.Assertions.assertEquals(HttpStatus.OK, script.getStatusCode());
        org.junit.jupiter.api.Assertions.assertTrue(script.getBody().contains("/api/projects"));

        ResponseEntity<String> styles = testRestTemplate.getForEntity(
                "http://localhost:" + port + "/styles.css",
                String.class
        );
        org.junit.jupiter.api.Assertions.assertEquals(HttpStatus.OK, styles.getStatusCode());
        org.junit.jupiter.api.Assertions.assertTrue(styles.getBody().contains("--purple"));

        ResponseEntity<String> unknownPage = testRestTemplate.getForEntity(
                "http://localhost:" + port + "/not-a-trace-route",
                String.class
        );
        org.junit.jupiter.api.Assertions.assertEquals(HttpStatus.NOT_FOUND, unknownPage.getStatusCode());
        org.junit.jupiter.api.Assertions.assertFalse(unknownPage.getBody().contains("id=\"app-shell\""));

        ResponseEntity<String> unknownApi = testRestTemplate.getForEntity(
                "http://localhost:" + port + "/api/not-a-trace-route",
                String.class
        );
        org.junit.jupiter.api.Assertions.assertEquals(HttpStatus.NOT_FOUND, unknownApi.getStatusCode());
        org.junit.jupiter.api.Assertions.assertFalse(unknownApi.getBody().contains("id=\"app-shell\""));
    }

    @Test
    void projectFilesSupportCreateListReadUpdateAndDelete() throws Exception {
        String projectId = createProject("File operations");
        mockMvc.perform(post("/api/projects/{projectId}/files", projectId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fileJson("docs/README.md", "first version")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.path").value("docs/README.md"))
                .andExpect(jsonPath("$.contentHash").value(sha256("first version")));

        mockMvc.perform(get("/api/projects/{projectId}/files", projectId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(get("/api/projects/{projectId}/files/content", projectId)
                        .param("path", "docs/README.md"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("first version"));

        mockMvc.perform(put("/api/projects/{projectId}/files", projectId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fileJson("docs/README.md", "updated version")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contentHash").value(sha256("updated version")));

        mockMvc.perform(delete("/api/projects/{projectId}/files", projectId)
                        .param("path", "docs/README.md"))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/projects/{projectId}/files/content", projectId)
                        .param("path", "docs/README.md"))
                .andExpect(status().isNotFound());
    }

    @Test
    void fileEndpointsPreserveEmptyUnicodeAndLargeUtf8Content() throws Exception {
        String projectId = createProject("Content edge cases");
        mockMvc.perform(post("/api/projects/{projectId}/files", projectId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fileJson("empty.txt", "")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.size").value(0))
                .andExpect(jsonPath("$.contentHash").value(sha256("")));

        String content = "東京 – café 🚀\n".repeat(25_000);
        mockMvc.perform(post("/api/projects/{projectId}/files", projectId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fileJson("unicode/large.txt", content)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.size").value(content.getBytes(StandardCharsets.UTF_8).length))
                .andExpect(jsonPath("$.contentHash").value(sha256(content)));

        mockMvc.perform(get("/api/projects/{projectId}/files/content", projectId)
                        .param("path", "unicode/large.txt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(content));
    }

    @Test
    void concurrentCommitsKeepUniqueIdsAndAValidParentChain() throws Exception {
        String projectId = createProject("Concurrent commits");
        createFile(projectId, "shared.txt", "same workspace content");
        int commitCount = 4;
        ExecutorService executor = Executors.newFixedThreadPool(commitCount);
        try {
            List<java.util.concurrent.Future<String>> responses =
                    java.util.stream.IntStream.range(0, commitCount)
                            .mapToObj(index -> executor.submit(() -> {
                                String body = objectMapper.writeValueAsString(new CommitRequest(
                                        "Concurrent commit " + index, null
                                ));
                                return mockMvc.perform(post("/api/projects/{projectId}/commits", projectId)
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content(body))
                                        .andReturn()
                                        .getResponse()
                                        .getContentAsString();
                            }))
                            .toList();

            var commitIds = new HashSet<String>();
            for (var responseFuture : responses) {
                String body = responseFuture.get(20, TimeUnit.SECONDS);
                JsonNode response = objectMapper.readTree(body);
                commitIds.add(response.get("commitId").asText());
            }
            org.junit.jupiter.api.Assertions.assertEquals(commitCount, commitIds.size());
            mockMvc.perform(get("/api/projects/{projectId}/commits", projectId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(commitCount));
            JsonNode graph = objectMapper.readTree(mockMvc.perform(
                            get("/api/projects/{projectId}/commits/graph", projectId))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
            int rootCommits = 0;
            for (JsonNode commit : graph.get("commits")) {
                JsonNode parent = commit.get("firstParentCommitId");
                if (parent == null || parent.isNull()) {
                    rootCommits++;
                } else {
                    org.junit.jupiter.api.Assertions.assertTrue(commitIds.contains(parent.asText()));
                }
            }
            org.junit.jupiter.api.Assertions.assertEquals(1, rootCommits);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void commitsCaptureHashesHistoryAndImmutableSnapshots() throws Exception {
        String projectId = createProject("Commit engine");
        createFile(projectId, "src/README.md", "one\nsame\n");
        createFile(projectId, "removed.txt", "remove me");
        createFile(projectId, "unchanged.txt", "keep me");

        JsonNode firstCommit = createCommit(projectId, "Initial commit");
        String firstCommitId = firstCommit.get("commitId").asText();
        String firstSnapshotHash = firstCommit.get("snapshotHash").asText();
        assertHash(firstCommit.get("files").get(1).get("contentHash").asText(), "one\nsame\n");
        org.junit.jupiter.api.Assertions.assertEquals(
                snapshotHash("removed.txt", "remove me", "src/README.md", "one\nsame\n",
                        "unchanged.txt", "keep me"),
                firstSnapshotHash
        );
        Path firstSnapshot = Path.of(
                "target", "trace-test-storage", "projects", projectId,
                "commits", firstCommitId, "files", "src", "README.md"
        );
        org.junit.jupiter.api.Assertions.assertEquals("one\nsame\n", Files.readString(firstSnapshot));

        mockMvc.perform(put("/api/projects/{projectId}/files", projectId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fileJson("src/README.md", "two\nsame\n")))
                .andExpect(status().isOk());
        createFile(projectId, "added.txt", "new file");
        mockMvc.perform(delete("/api/projects/{projectId}/files", projectId)
                        .param("path", "removed.txt"))
                .andExpect(status().isNoContent());

        JsonNode secondCommit = createCommit(projectId, "Second commit");
        assertHash(secondCommit.get("files").get(1).get("contentHash").asText(), "two\nsame\n");
        org.junit.jupiter.api.Assertions.assertEquals("one\nsame\n", Files.readString(firstSnapshot));
        org.junit.jupiter.api.Assertions.assertNotEquals(firstSnapshotHash, secondCommit.get("snapshotHash").asText());

        mockMvc.perform(get("/api/projects/{projectId}/commits", projectId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].fileCount").value(3));
        mockMvc.perform(get("/api/projects/{projectId}/commits/{commitId}", projectId, firstCommitId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshotHash").value(firstSnapshotHash))
                .andExpect(jsonPath("$.files.length()").value(3));
    }

    @Test
    void restoreReplacesWorkspaceWithoutCreatingACommit() throws Exception {
        String projectId = createProject("Restore");
        createFile(projectId, "README.md", "original");
        JsonNode first = createCommit(projectId, "Original");
        mockMvc.perform(put("/api/projects/{projectId}/files", projectId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fileJson("README.md", "changed")))
                .andExpect(status().isOk());
        createFile(projectId, "new.txt", "new");
        JsonNode second = createCommit(projectId, "Changed");

        mockMvc.perform(post("/api/projects/{projectId}/commits/{commitId}/restore",
                        projectId, first.get("commitId").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESTORED"));
        mockMvc.perform(get("/api/projects/{projectId}/files/content", projectId).param("path", "README.md"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("original"));
        mockMvc.perform(get("/api/projects/{projectId}/files/content", projectId).param("path", "new.txt"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/projects/{projectId}/commits", projectId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        org.junit.jupiter.api.Assertions.assertNotEquals(
                first.get("commitId").asText(), second.get("commitId").asText()
        );
    }

    @Test
    void comparisonReportsAddedModifiedDeletedAndUnchangedFiles() throws Exception {
        String projectId = createProject("Comparison");
        createFile(projectId, "modified.txt", "before\ncommon\n");
        createFile(projectId, "deleted.txt", "will be deleted");
        createFile(projectId, "same.txt", "same");
        JsonNode first = createCommit(projectId, "Before changes");

        mockMvc.perform(put("/api/projects/{projectId}/files", projectId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fileJson("modified.txt", "after\ncommon\n")))
                .andExpect(status().isOk());
        createFile(projectId, "added.txt", "new file");
        mockMvc.perform(delete("/api/projects/{projectId}/files", projectId).param("path", "deleted.txt"))
                .andExpect(status().isNoContent());
        JsonNode second = createCommit(projectId, "After changes");

        mockMvc.perform(get("/api/projects/{projectId}/commits/compare", projectId)
                        .param("from", first.get("commitId").asText())
                        .param("to", second.get("commitId").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.files[0].path").value("added.txt"))
                .andExpect(jsonPath("$.files[0].changeType").value("ADDED"))
                .andExpect(jsonPath("$.files[1].path").value("deleted.txt"))
                .andExpect(jsonPath("$.files[1].changeType").value("DELETED"))
                .andExpect(jsonPath("$.files[2].path").value("modified.txt"))
                .andExpect(jsonPath("$.files[2].changeType").value("MODIFIED"))
                .andExpect(jsonPath("$.files[2].diff[0]").value("- before"))
                .andExpect(jsonPath("$.files[2].diff[1]").value("+ after"))
                .andExpect(jsonPath("$.files[3].path").value("same.txt"))
                .andExpect(jsonPath("$.files[3].changeType").value("UNCHANGED"));
    }

    @Test
    void rejectsPathTraversalAndAbsolutePaths() throws Exception {
        String projectId = createProject("Path validation");
        for (String path : new String[]{"../escape.txt", "src/../../escape.txt", "/absolute.txt", "C:/escape.txt"}) {
            mockMvc.perform(post("/api/projects/{projectId}/files", projectId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(fileJson(path, "must not be written")))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(get("/api/projects/{projectId}/files", projectId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

        @Test
        void branchesKeepIndependentHistoryAndCanFastForward() throws Exception {
            String projectId = createProject("Branch project");
            createFile(projectId, "README.md", "main\n");
            String mainCommit = createCommit(projectId, "main baseline").get("commitId").asText();

            String featureBranch = createBranch(projectId, "feature-ui");
            checkout(projectId, featureBranch);
            createFile(projectId, "feature.txt", "feature work\n");
            String featureCommit = createCommit(projectId, "feature work").get("commitId").asText();

            checkout(projectId, defaultBranch(projectId));
            mockMvc.perform(get("/api/projects/{projectId}/commits", projectId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].commitId").value(mainCommit));

            mockMvc.perform(post("/api/projects/{projectId}/branches/{targetBranchId}/merge", projectId,
                                    defaultBranch(projectId))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "sourceBranchId", featureBranch,
                                    "message", "Fast-forward feature"
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("FAST_FORWARD"));

            mockMvc.perform(get("/api/projects/{projectId}/files/content", projectId)
                            .param("path", "feature.txt"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content").value("feature work\n"));
            mockMvc.perform(get("/api/projects/{projectId}/branches/{branchId}", projectId, featureBranch))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.headCommitId").value(featureCommit));
            mockMvc.perform(get("/api/projects/{projectId}/branches", projectId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[?(@.active == true)].name").value("main"));
        }

        @Test
        void commitGraphIncludesBranchHeadsParentsAndAuthorship() throws Exception {
            String projectId = createProject("Commit graph");
            createFile(projectId, "README.md", "main\n");
            JsonNode firstCommit = createCommit(projectId, "Initial", "Graph Author");
            String firstCommitId = firstCommit.get("commitId").asText();
            String mainBranchId = defaultBranch(projectId);

            String featureBranchId = createBranch(projectId, "feature/graph");
            checkout(projectId, featureBranchId);
            updateFile(projectId, "README.md", "feature\n");
            JsonNode featureCommit = createCommit(projectId, "Feature update", "Feature Author");
            String featureCommitId = featureCommit.get("commitId").asText();

            String response = mockMvc.perform(get("/api/projects/{projectId}/commits/graph", projectId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.activeBranchId").value(featureBranchId))
                    .andExpect(jsonPath("$.branches.length()").value(2))
                    .andExpect(jsonPath("$.commits.length()").value(2))
                    .andReturn().getResponse().getContentAsString();
            JsonNode graph = objectMapper.readTree(response);
            JsonNode initial = findJsonByField(graph.get("commits"), "commitId", firstCommitId);
            JsonNode feature = findJsonByField(graph.get("commits"), "commitId", featureCommitId);
            org.junit.jupiter.api.Assertions.assertEquals("Graph Author", initial.get("author").asText());
            org.junit.jupiter.api.Assertions.assertEquals("Feature Author", feature.get("author").asText());
            org.junit.jupiter.api.Assertions.assertEquals(firstCommitId, feature.get("firstParentCommitId").asText());
            org.junit.jupiter.api.Assertions.assertTrue(initial.get("firstParentCommitId").isNull());

            JsonNode main = findJsonByField(graph.get("branches"), "branchId", mainBranchId);
            JsonNode featureBranch = findJsonByField(graph.get("branches"), "branchId", featureBranchId);
            org.junit.jupiter.api.Assertions.assertEquals(firstCommitId, main.get("headCommitId").asText());
            org.junit.jupiter.api.Assertions.assertEquals(featureCommitId, featureBranch.get("headCommitId").asText());
        }

        @Test
        void createsTwoParentMergeAndPersistsThenCompletesConflictResolution() throws Exception {
            String projectId = createProject("Merge project");
            createFile(projectId, "shared.txt", "one\ntwo\n");
            createCommit(projectId, "baseline");

            String feature = createBranch(projectId, "feature");
            checkout(projectId, feature);
            updateFile(projectId, "shared.txt", "feature\ntwo\n");
            String featureCommitId = createCommit(projectId, "feature edit").get("commitId").asText();

            String main = defaultBranch(projectId);
            checkout(projectId, main);
            updateFile(projectId, "shared.txt", "one\nmain\n");
            String mainCommitId = createCommit(projectId, "main edit").get("commitId").asText();

            String mergeResponse = mockMvc.perform(post("/api/projects/{projectId}/branches/{targetBranchId}/merge",
                                    projectId, main)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "sourceBranchId", feature,
                                    "message", "Merge feature",
                                    "author", "Merge Author"
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("MERGED"))
                    .andReturn().getResponse().getContentAsString();
            String mergeCommitId = objectMapper.readTree(mergeResponse).get("mergeCommitId").asText();
            var mergeCommit = versionCommitRepository.findByCommitIdAndProjectId(mergeCommitId, Long.valueOf(projectId))
                    .orElseThrow();
            org.junit.jupiter.api.Assertions.assertNotNull(mergeCommit.getFirstParent());
            org.junit.jupiter.api.Assertions.assertNotNull(mergeCommit.getSecondParent());
            org.junit.jupiter.api.Assertions.assertEquals("Merge Author", mergeCommit.getAuthor());
            String graphResponse = mockMvc.perform(get("/api/projects/{projectId}/commits/graph", projectId))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            JsonNode graphMergeCommit = findJsonByField(
                    objectMapper.readTree(graphResponse).get("commits"), "commitId", mergeCommitId
            );
            org.junit.jupiter.api.Assertions.assertEquals(
                    mainCommitId, graphMergeCommit.get("firstParentCommitId").asText()
            );
            org.junit.jupiter.api.Assertions.assertEquals(
                    featureCommitId, graphMergeCommit.get("secondParentCommitId").asText()
            );
            org.junit.jupiter.api.Assertions.assertEquals("Merge Author", graphMergeCommit.get("author").asText());

            mockMvc.perform(get("/api/projects/{projectId}/files/content", projectId)
                            .param("path", "shared.txt"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content").value("feature\nmain\n"));

            String conflicting = createBranch(projectId, "conflicting");
            checkout(projectId, conflicting);
            updateFile(projectId, "shared.txt", "feature branch\nmain\n");
            createCommit(projectId, "conflicting feature edit");
            checkout(projectId, main);
            updateFile(projectId, "shared.txt", "main branch\nmain\n");
            createCommit(projectId, "conflicting main edit");

            String conflictResponse = mockMvc.perform(post("/api/projects/{projectId}/branches/{targetBranchId}/merge",
                                    projectId, main)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "sourceBranchId", conflicting,
                                    "message", "Resolve overlapping edits",
                                    "author", "Conflict Author"
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CONFLICTS"))
                    .andExpect(jsonPath("$.conflicts[0].conflictType").value("TEXT_OVERLAP"))
                    .andReturn().getResponse().getContentAsString();
            String pendingMergeId = objectMapper.readTree(conflictResponse).get("pendingMergeId").asText();
            org.junit.jupiter.api.Assertions.assertTrue(pendingMergeRepository.existsById(pendingMergeId));
            AIContextBuilder.MergeContext aiMergeContext = aiContextBuilder.mergeConflict(
                    Long.valueOf(projectId), main, "shared.txt"
            );
            org.junit.jupiter.api.Assertions.assertTrue(aiMergeContext.json().contains("feature branch"));
            org.junit.jupiter.api.Assertions.assertTrue(aiMergeContext.json().contains("main branch"));
            org.junit.jupiter.api.Assertions.assertTrue(aiMergeContext.json().contains("feature\\nmain\\n"));

            mockMvc.perform(get("/api/projects/{projectId}/branches/{branchId}/conflicts", projectId, main))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.pending").value(true))
                    .andExpect(jsonPath("$.unresolvedCount").value(1));

            String resolvedMergeResponse = mockMvc.perform(post("/api/projects/{projectId}/branches/{branchId}/resolve-conflict", projectId, main)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "path", "shared.txt",
                                    "strategy", "MANUAL",
                                    "content", "combined resolution\nmain\n"
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("MERGED"))
                    .andExpect(jsonPath("$.mergeCommitId").isNotEmpty())
                    .andReturn().getResponse().getContentAsString();
            String resolvedMergeCommitId = objectMapper.readTree(resolvedMergeResponse).get("mergeCommitId").asText();
            var resolvedMergeCommit = versionCommitRepository
                    .findByCommitIdAndProjectId(resolvedMergeCommitId, Long.valueOf(projectId))
                    .orElseThrow();
            org.junit.jupiter.api.Assertions.assertEquals("Conflict Author", resolvedMergeCommit.getAuthor());
            org.junit.jupiter.api.Assertions.assertFalse(pendingMergeRepository.existsById(pendingMergeId));
            mockMvc.perform(get("/api/projects/{projectId}/files/content", projectId)
                            .param("path", "shared.txt"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content").value("combined resolution\nmain\n"));
        }

    @Test
    void reportsAddAddAndDeleteModifyConflictsWithoutLosingEitherVersion() throws Exception {
        String projectId = createProject("File conflicts");
        createFile(projectId, "changing.txt", "baseline\n");
        createCommit(projectId, "baseline");
        String source = createBranch(projectId, "source");
        String target = defaultBranch(projectId);

        checkout(projectId, source);
        mockMvc.perform(delete("/api/projects/{projectId}/files", projectId).param("path", "changing.txt"))
                .andExpect(status().isNoContent());
        createFile(projectId, "new-file.txt", "source content");
        createCommit(projectId, "source deletes and adds");

        checkout(projectId, target);
        updateFile(projectId, "changing.txt", "target content");
        createFile(projectId, "new-file.txt", "target content");
        createCommit(projectId, "target edits and adds");

        String response = mockMvc.perform(post("/api/projects/{projectId}/branches/{targetBranchId}/merge",
                                projectId, target)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceBranchId", source,
                                "message", "Merge file changes"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFLICTS"))
                .andExpect(jsonPath("$.conflicts.length()").value(2))
                .andExpect(jsonPath("$.conflicts[0].conflictType").value("DELETE_MODIFY_SOURCE_DELETED"))
                .andExpect(jsonPath("$.conflicts[1].conflictType").value("ADD_ADD"))
                .andReturn().getResponse().getContentAsString();
        String pendingMergeId = objectMapper.readTree(response).get("pendingMergeId").asText();

        mockMvc.perform(post("/api/projects/{projectId}/branches/{branchId}/resolve-conflict", projectId, target)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "path", "changing.txt",
                                "strategy", "TARGET"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFLICTS"));
        mockMvc.perform(post("/api/projects/{projectId}/branches/{branchId}/resolve-conflict", projectId, target)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "path", "new-file.txt",
                                "strategy", "SOURCE"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MERGED"));
        org.junit.jupiter.api.Assertions.assertFalse(pendingMergeRepository.existsById(pendingMergeId));
        mockMvc.perform(get("/api/projects/{projectId}/files/content", projectId).param("path", "changing.txt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("target content"));
        mockMvc.perform(get("/api/projects/{projectId}/files/content", projectId).param("path", "new-file.txt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("source content"));
    }

    @Test
    void rejectsDirtyCheckoutAndMergingUnrelatedHistories() throws Exception {
        String projectId = createProject("Dirty branch");
        createFile(projectId, "file.txt", "baseline");
        createCommit(projectId, "baseline");
        String side = createBranch(projectId, "side");
        checkout(projectId, side);
        updateFile(projectId, "file.txt", "uncommitted");
        mockMvc.perform(post("/api/projects/{projectId}/branches/{branchId}/checkout", projectId, defaultBranch(projectId)))
                .andExpect(status().isConflict());
        createCommit(projectId, "save side work");

        String unrelatedProjectId = createProject("Unrelated histories");
        String unrelated = createBranch(unrelatedProjectId, "unrelated");
        createFile(unrelatedProjectId, "main.txt", "main history");
        createCommit(unrelatedProjectId, "main root");
        String main = defaultBranch(unrelatedProjectId);
        checkout(unrelatedProjectId, unrelated);
        createFile(unrelatedProjectId, "side.txt", "side history");
        createCommit(unrelatedProjectId, "side root");
        checkout(unrelatedProjectId, main);
        mockMvc.perform(post("/api/projects/{projectId}/branches/{targetBranchId}/merge",
                                unrelatedProjectId, main)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceBranchId", unrelated,
                                "message", "Should not merge unrelated roots"
                        ))))
                .andExpect(status().isConflict())
                        .andExpect(jsonPath("$.message").value("Branches have unrelated commit histories and cannot be merged automatically"));
    }

    @Test
    void detectsBinaryConflictsAndAllowsChoosingASnapshotVersion() throws Exception {
        String projectId = createProject("Binary conflict");
        createFile(projectId, "asset.bin", "base");
        createCommit(projectId, "binary baseline");
        String source = createBranch(projectId, "binary-source");
        String target = defaultBranch(projectId);
        Path workspace = workspaceService.workspaceDirectory(Long.valueOf(projectId), true);

        checkout(projectId, source);
        byte[] sourceBytes = new byte[]{0, (byte) 0xFF, 1};
        Files.write(workspace.resolve("asset.bin"), sourceBytes);
        createCommit(projectId, "source binary edit");

        checkout(projectId, target);
        byte[] targetBytes = new byte[]{0, 2, (byte) 0xFE};
        Files.write(workspace.resolve("asset.bin"), targetBytes);
        createCommit(projectId, "target binary edit");

        mockMvc.perform(post("/api/projects/{projectId}/branches/{targetBranchId}/merge", projectId, target)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceBranchId", source,
                                "message", "Resolve binary asset"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFLICTS"))
                .andExpect(jsonPath("$.conflicts[0].conflictType").value("BINARY_CONTENT"))
                .andExpect(jsonPath("$.conflicts[0].binary").value(true));

        mockMvc.perform(post("/api/projects/{projectId}/branches/{branchId}/resolve-conflict", projectId, target)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "path", "asset.bin",
                                "strategy", "SOURCE"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MERGED"));
        org.junit.jupiter.api.Assertions.assertArrayEquals(sourceBytes, Files.readAllBytes(workspace.resolve("asset.bin")));
    }

        private String defaultBranch(String projectId) throws Exception {
            String body = mockMvc.perform(get("/api/projects/{projectId}/branches", projectId))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            for (JsonNode branch : objectMapper.readTree(body)) {
                if (branch.get("defaultBranch").asBoolean()) return branch.get("branchId").asText();
            }
            throw new AssertionError("Default branch was not returned");
        }

        private String createBranch(String projectId, String name) throws Exception {
            String body = mockMvc.perform(post("/api/projects/{projectId}/branches", projectId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("name", name))))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            return objectMapper.readTree(body).get("branchId").asText();
        }

        private void checkout(String projectId, String branchId) throws Exception {
            mockMvc.perform(post("/api/projects/{projectId}/branches/{branchId}/checkout", projectId, branchId))
                    .andExpect(status().isOk());
        }

        private void updateFile(String projectId, String path, String content) throws Exception {
            mockMvc.perform(put("/api/projects/{projectId}/files", projectId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("path", path, "content", content))))
                    .andExpect(status().isOk());
        }

    @Test
    void deletingACommittedProjectRemovesItsWorkspaceAndSnapshots() throws Exception {
        String projectId = createProject("Delete committed project");
        createFile(projectId, "README.md", "saved");
        JsonNode commit = createCommit(projectId, "Keep no data after project deletion");
        Path projectWorkspace = Path.of("target", "trace-test-workspace", "projects", projectId);
        Path projectSnapshots = Path.of("target", "trace-test-storage", "projects", projectId);
        org.junit.jupiter.api.Assertions.assertTrue(Files.exists(projectWorkspace));
        org.junit.jupiter.api.Assertions.assertTrue(Files.exists(projectSnapshots));

        mockMvc.perform(delete("/api/projects/{projectId}", projectId))
                .andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertFalse(Files.exists(projectWorkspace));
        org.junit.jupiter.api.Assertions.assertFalse(Files.exists(projectSnapshots));
        mockMvc.perform(get("/api/projects/{projectId}/commits/{commitId}",
                        projectId, commit.get("commitId").asText()))
                .andExpect(status().isNotFound());
    }

    private String createProject(String name) throws Exception {
        String response = mockMvc.perform(post("/api/projects")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("name", name))))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(response).get("id").asText();
    }

    private void createFile(String projectId, String path, String content) throws Exception {
        mockMvc.perform(post("/api/projects/{projectId}/files", projectId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fileJson(path, content)))
                .andExpect(status().isCreated());
    }

    private JsonNode createCommit(String projectId, String message) throws Exception {
        return createCommit(projectId, message, null);
    }

    private JsonNode createCommit(String projectId, String message, String author) throws Exception {
        Map<String, Object> request = new java.util.HashMap<>();
        request.put("message", message);
        if (author != null) request.put("author", author);
        String response = mockMvc.perform(post("/api/projects/{projectId}/commits", projectId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(response);
    }

    private JsonNode findJsonByField(JsonNode values, String field, String expected) {
        for (JsonNode value : values) {
            if (expected.equals(value.path(field).asText())) return value;
        }
        throw new AssertionError("Could not find " + field + " value " + expected);
    }

    private String fileJson(String path, String content) throws Exception {
        return objectMapper.writeValueAsString(java.util.Map.of("path", path, "content", content));
    }

    private String sha256(String content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(content.getBytes(StandardCharsets.UTF_8)));
    }

    private void assertHash(String actual, String content) throws Exception {
        org.junit.jupiter.api.Assertions.assertEquals(sha256(content), actual);
    }

    private String snapshotHash(String... pathAndContents) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (int index = 0; index < pathAndContents.length; index += 2) {
            digest.update(pathAndContents[index].getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(sha256(pathAndContents[index + 1]).getBytes(StandardCharsets.US_ASCII));
            digest.update((byte) '\n');
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
