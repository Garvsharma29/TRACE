package com.versionx.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.versionx.dto.BranchResponse;
import com.versionx.dto.CommitComparisonResponse;
import com.versionx.dto.CommitDetailResponse;
import com.versionx.dto.CommitFileResponse;
import com.versionx.dto.CommitGraphResponse;
import com.versionx.dto.FileDifferenceResponse;
import com.versionx.dto.MergeConflictResponse;
import com.versionx.dto.PendingMergeResponse;
import com.versionx.dto.ProjectResponse;
import com.versionx.entity.SnapshotFile;
import com.versionx.exception.AIContextTooLargeException;
import com.versionx.exception.ResourceConflictException;
import com.versionx.exception.ResourceNotFoundException;
import com.versionx.exception.StorageException;
import com.versionx.repository.SnapshotFileRepository;
import com.versionx.util.RelativePath;
import com.versionx.util.Sha256;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

@Service
public class AIContextBuilder {

    private static final int MAX_FILES = 80;
    private static final int MAX_FILE_BYTES = 16_000;
    private static final int MAX_CONTEXT_CHARS = 48_000;
    private static final int MAX_CHANGE_ITEMS = 30;
    private static final int MAX_SOURCE_CONTEXT_CHARS = 24_000;

    private final ProjectService projectService;
    private final WorkspaceService workspaceService;
    private final CommitService commitService;
    private final MergeService mergeService;
    private final SnapshotFileRepository snapshotFileRepository;
    private final SnapshotStorageService snapshotStorageService;
    private final ProjectOperationLock operationLock;
    private final ObjectMapper objectMapper;

    public AIContextBuilder(
            ProjectService projectService,
            WorkspaceService workspaceService,
            CommitService commitService,
            MergeService mergeService,
            SnapshotFileRepository snapshotFileRepository,
            SnapshotStorageService snapshotStorageService,
            ProjectOperationLock operationLock,
            ObjectMapper objectMapper
    ) {
        this.projectService = projectService;
        this.workspaceService = workspaceService;
        this.commitService = commitService;
        this.mergeService = mergeService;
        this.snapshotFileRepository = snapshotFileRepository;
        this.snapshotStorageService = snapshotStorageService;
        this.operationLock = operationLock;
        this.objectMapper = objectMapper;
    }

    public AnalysisContext workingTree(Long projectId) {
        return operationLock.execute(projectId, () -> {
            ProjectResponse project = projectService.findById(projectId);
            CommitGraphResponse graph = commitService.graph(projectId);
            BranchResponse activeBranch = graph.branches().stream()
                    .filter(BranchResponse::active)
                    .findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException("No active branch exists"));
            CommitDetailResponse head = activeBranch.headCommitId() == null
                    ? null : commitService.detail(projectId, activeBranch.headCommitId());
            Map<String, CommitFileResponse> committedFiles = head == null
                    ? Map.of()
                    : head.files().stream().collect(Collectors.toMap(
                            CommitFileResponse::path, file -> file, (first, second) -> first, TreeMap::new
                    ));

            List<WorkspaceService.WorkspaceFile> workspaceFiles = workspaceService.inspectWorkspace(projectId);
            Map<String, WorkingFile> currentFiles = new TreeMap<>();
            int processed = 0;
            for (WorkspaceService.WorkspaceFile file : workspaceFiles) {
                if (processed++ >= MAX_FILES) break;
                currentFiles.put(file.relativePath(), readWorkingFile(file));
            }

            List<Map<String, Object>> changes = new ArrayList<>();
            List<SourceFile> sources = new ArrayList<>();
            Set<String> allPaths = new java.util.TreeSet<>(committedFiles.keySet());
            allPaths.addAll(currentFiles.keySet());
            int omitted = Math.max(0, workspaceFiles.size() - currentFiles.size());
            for (String path : allPaths) {
                CommitFileResponse before = committedFiles.get(path);
                WorkingFile after = currentFiles.get(path);
                String type;
                if (before == null) type = "ADDED";
                else if (after == null) {
                    if (omitted > 0) continue;
                    type = "DELETED";
                } else if (before.contentHash().equals(after.hash())) continue;
                else type = "MODIFIED";

                if (changes.size() >= MAX_CHANGE_ITEMS) {
                    omitted++;
                    continue;
                }

                String oldContent = before == null ? null : readSnapshotText(projectId, head.commitId(), path, before.size());
                String newContent = after == null ? null : after.text();
                Map<String, Object> change = new LinkedHashMap<>();
                change.put("path", path);
                change.put("changeType", type);
                change.put("beforeHash", before == null ? null : before.contentHash());
                change.put("afterHash", after == null ? null : after.hash());
                change.put("diff", textDiff(oldContent, newContent));
                if (newContent == null && after != null) {
                    change.put("contentNote", "Current content omitted because it is binary or exceeds the per-file context limit.");
                }
                changes.add(change);
                if (newContent != null) sources.add(new SourceFile(path, newContent));
            }

            Map<String, Object> context = new LinkedHashMap<>();
            context.put("project", Map.of("id", project.id(), "name", project.name()));
            context.put("activeBranch", Map.of(
                    "name", activeBranch.name(),
                    "branchId", activeBranch.branchId(),
                    "headCommitId", activeBranch.headCommitId() == null ? "" : activeBranch.headCommitId()
            ));
            context.put("headCommitMessage", head == null ? null : head.message());
            context.put("workspaceFileCount", workspaceFiles.size());
            context.put("omittedDueToContextLimits", omitted);
            return boundedAnalysis(context, changes, sources);
        });
    }

    public AnalysisContext commit(Long projectId, String commitId) {
        return operationLock.execute(projectId, () -> {
            ProjectResponse project = projectService.findById(projectId);
            CommitDetailResponse commit = commitService.detail(projectId, commitId);
            CommitComparisonResponse comparison = commit.firstParentCommitId() == null
                    ? null
                    : commitService.compare(projectId, commit.firstParentCommitId(), commit.commitId());
            Map<String, CommitFileResponse> commitFiles = commit.files().stream()
                    .collect(Collectors.toMap(
                            CommitFileResponse::path, file -> file, (first, second) -> first, TreeMap::new
                    ));
            List<Map<String, Object>> changes = new ArrayList<>();
            List<SourceFile> sources = new ArrayList<>();
            if (comparison == null) {
                for (CommitFileResponse file : commit.files().stream()
                        .sorted(Comparator.comparing(CommitFileResponse::path))
                        .limit(MAX_CHANGE_ITEMS)
                        .toList()) {
                    changes.add(Map.of(
                            "path", file.path(),
                            "changeType", "ADDED",
                            "diff", List.of("+ " + preview(readSnapshotText(projectId, commit.commitId(), file.path(), file.size())))
                    ));
                    addSource(projectId, commit, file, sources);
                }
            } else {
                for (FileDifferenceResponse file : comparison.files()) {
                    if (file.changeType().name().equals("UNCHANGED")) continue;
                    if (changes.size() >= MAX_CHANGE_ITEMS) break;
                    Map<String, Object> change = new LinkedHashMap<>();
                    change.put("path", file.path());
                    change.put("changeType", file.changeType().name());
                    change.put("diff", file.diff());
                    changes.add(change);
                    CommitFileResponse currentFile = commitFiles.get(file.path());
                    if (currentFile != null) addSource(projectId, commit, currentFile, sources);
                }
            }
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("project", Map.of("id", project.id(), "name", project.name()));
            metadata.put("commitId", commit.commitId());
            metadata.put("message", commit.message());
            metadata.put("author", commit.author() == null ? "Not recorded" : commit.author());
            metadata.put("createdAt", commit.createdAt());
            metadata.put("snapshotHash", commit.snapshotHash());
            metadata.put("firstParentCommitId", commit.firstParentCommitId());
            metadata.put("secondParentCommitId", commit.secondParentCommitId());
            metadata.put("comparison", "Changes are compared with the first parent; root commits compare against an empty tree.");
            return boundedAnalysis(metadata, changes, sources);
        });
    }

    public MergeContext mergeConflict(Long projectId, String branchId, String requestedPath) {
        return operationLock.execute(projectId, () -> {
            String path = RelativePath.normalize(requestedPath);
            PendingMergeResponse pending = mergeService.conflicts(projectId, branchId);
            if (!pending.pending()) {
                throw new ResourceNotFoundException("No pending merge exists for this branch");
            }
            MergeConflictResponse conflict = pending.conflicts().stream()
                    .filter(item -> item.path().equals(path))
                    .findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException("No merge conflict exists for " + path));
            if (conflict.resolved()) {
                throw new ResourceConflictException("This merge conflict has already been resolved");
            }
            if (conflict.binary()) {
                throw new ResourceConflictException("AI merge assistance is available only for UTF-8 text conflicts");
            }
            Map<String, Object> context = new LinkedHashMap<>();
            context.put("branchId", branchId);
            context.put("pendingMergeId", pending.pendingMergeId());
            context.put("baseCommitId", pending.baseCommitId());
            context.put("sourceBranchId", pending.sourceBranchId());
            context.put("targetBranchId", pending.targetBranchId());
            context.put("path", conflict.path());
            context.put("conflictType", conflict.conflictType());
            context.put("baseContent", bounded(conflict.baseContent()));
            context.put("sourceContent", bounded(conflict.sourceContent()));
            context.put("targetContent", bounded(conflict.targetContent()));
            return new MergeContext(toJson(context), path);
        });
    }

    public AnalysisContext project(Long projectId, List<String> requestedPaths) {
        return operationLock.execute(projectId, () -> {
            ProjectResponse project = projectService.findById(projectId);
            CommitGraphResponse graph = commitService.graph(projectId);
            List<WorkspaceService.WorkspaceFile> files = workspaceService.inspectWorkspace(projectId);
            Map<String, WorkspaceService.WorkspaceFile> fileByPath = files.stream()
                    .collect(Collectors.toMap(
                            WorkspaceService.WorkspaceFile::relativePath,
                            file -> file,
                            (first, second) -> first,
                            TreeMap::new
                    ));
            List<String> paths = requestedPaths == null ? List.of() : requestedPaths.stream()
                    .map(RelativePath::normalize)
                    .distinct()
                    .toList();
            for (String path : paths) {
                if (!fileByPath.containsKey(path)) {
                    throw new ResourceNotFoundException("Selected file is not present in the current workspace: " + path);
                }
            }
            List<SourceFile> sources = new ArrayList<>();
            int sourceChars = 0;
            for (String path : paths) {
                WorkingFile file = readWorkingFile(fileByPath.get(path));
                if (file.text() != null) {
                    sourceChars += file.text().length();
                    if (sourceChars > MAX_SOURCE_CONTEXT_CHARS) {
                        throw new AIContextTooLargeException("Selected source files exceed the AI context limit; select fewer or smaller files.");
                    }
                    sources.add(new SourceFile(path, file.text()));
                }
            }
            BranchResponse activeBranch = graph.branches().stream()
                    .filter(BranchResponse::active)
                    .findFirst()
                    .orElse(null);
            Map<String, Object> context = new LinkedHashMap<>();
            context.put("project", Map.of("id", project.id(), "name", project.name(),
                    "description", project.description() == null ? "" : project.description()));
            context.put("workspaceFilePaths", files.stream()
                    .limit(MAX_FILES)
                    .map(WorkspaceService.WorkspaceFile::relativePath)
                    .toList());
            context.put("omittedFileCount", Math.max(0, files.size() - MAX_FILES));
            context.put("activeBranch", activeBranch == null ? null : Map.of(
                    "name", activeBranch.name(),
                    "headCommitId", activeBranch.headCommitId() == null ? "" : activeBranch.headCommitId()
            ));
            context.put("recentCommits", graph.commits().stream().limit(10).map(commit -> Map.of(
                    "commitId", commit.commitId(),
                    "message", commit.message(),
                    "firstParentCommitId", commit.firstParentCommitId() == null ? "" : commit.firstParentCommitId(),
                    "secondParentCommitId", commit.secondParentCommitId() == null ? "" : commit.secondParentCommitId()
            )).toList());
            context.put("selectedFiles", sources.stream().map(source -> Map.of(
                    "path", source.path(),
                    "content", source.content()
            )).toList());
            context.put("selectedFilesOmitted", paths.stream()
                    .filter(path -> sources.stream().noneMatch(source -> source.path().equals(path)))
                    .toList());
            return new AnalysisContext(toJson(context), List.copyOf(sources), List.of());
        });
    }

    private void addSource(Long projectId, CommitDetailResponse commit, CommitFileResponse file, List<SourceFile> sources) {
        String content = readSnapshotText(projectId, commit.commitId(), file.path(), file.size());
        if (content != null) sources.add(new SourceFile(file.path(), content));
    }

    private WorkingFile readWorkingFile(WorkspaceService.WorkspaceFile file) {
        try {
            String hash;
            String text = null;
            try (var input = Files.newInputStream(file.absolutePath())) {
                byte[] bytes = input.readNBytes(MAX_FILE_BYTES + 1);
                if (bytes.length <= MAX_FILE_BYTES) {
                    hash = Sha256.hash(bytes);
                    text = decodeUtf8(bytes);
                } else {
                    try (var fullFile = Files.newInputStream(file.absolutePath())) {
                        hash = Sha256.hash(fullFile);
                    }
                }
            }
            return new WorkingFile(hash, text);
        } catch (IOException exception) {
            throw new StorageException("Unable to read project files for AI context", exception);
        }
    }

    private String readSnapshotText(Long projectId, String commitId, String path, long size) {
        if (size > MAX_FILE_BYTES || commitId == null) return null;
        SnapshotFile file = snapshotFileRepository
                .findByVersionCommitCommitIdAndRelativePath(commitId, path)
                .orElse(null);
        if (file == null) return null;
        return decodeUtf8(snapshotStorageService.readSnapshotFile(file));
    }

    private String decodeUtf8(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException exception) {
            return null;
        }
    }

    private List<String> textDiff(String before, String after) {
        if (before == null && after == null) return List.of("Text diff unavailable for binary or oversized content.");
        if (before == null) return List.of("+ " + preview(after));
        if (after == null) return List.of("- " + preview(before));
        if (before.equals(after)) return List.of();
        List<String> lines = new ArrayList<>();
        for (String line : before.split("\\R", -1)) lines.add("- " + shortenedLine(line));
        for (String line : after.split("\\R", -1)) lines.add("+ " + shortenedLine(line));
        return lines.stream().limit(60).toList();
    }

    private String preview(String content) {
        if (content == null) return "[content unavailable]";
        return content.length() <= MAX_CONTEXT_CHARS
                ? content : content.substring(0, MAX_CONTEXT_CHARS) + "\n[truncated]";
    }

    private String bounded(String content) {
        return content == null ? null : preview(content);
    }

    private String toJson(Object value) {
        try {
            String json = objectMapper.writeValueAsString(value);
            if (json.length() > MAX_CONTEXT_CHARS) {
                throw new AIContextTooLargeException("Project context exceeds the AI request size limit.");
            }
            return json;
        } catch (JsonProcessingException exception) {
            throw new AIContextTooLargeException("Unable to prepare project context for AI analysis.");
        }
    }

    private AnalysisContext boundedAnalysis(
            Map<String, Object> context,
            List<Map<String, Object>> changes,
            List<SourceFile> sources
    ) {
        List<Map<String, Object>> includedChanges = new ArrayList<>(changes);
        List<SourceFile> includedSources = new ArrayList<>();
        int sourceChars = 0;
        for (SourceFile source : sources) {
            if (sourceChars + source.content().length() > MAX_SOURCE_CONTEXT_CHARS) break;
            includedSources.add(source);
            sourceChars += source.content().length();
        }
        context.put("changes", includedChanges);
        context.put("sourceFiles", sourcePayload(includedSources));
        int omitted = Math.max(0, changes.size() - includedChanges.size())
                + Math.max(0, sources.size() - includedSources.size());
        while (true) {
            context.put("omittedDueToContextLimits", omitted);
            try {
                return new AnalysisContext(
                        toJson(context),
                        List.copyOf(includedSources),
                        List.copyOf(includedChanges)
                );
            } catch (AIContextTooLargeException tooLarge) {
                if (!includedChanges.isEmpty()) {
                    Map<String, Object> removed = includedChanges.remove(includedChanges.size() - 1);
                    String removedPath = String.valueOf(removed.get("path"));
                    includedSources.removeIf(source -> source.path().equals(removedPath));
                    omitted++;
                } else if (!includedSources.isEmpty()) {
                    includedSources.remove(includedSources.size() - 1);
                    omitted++;
                } else {
                    throw new AIContextTooLargeException("Project context exceeds the AI request size limit.");
                }
                context.put("sourceFiles", sourcePayload(includedSources));
            }
        }
    }

    private List<Map<String, String>> sourcePayload(List<SourceFile> sources) {
        return sources.stream().map(source -> Map.of(
                "path", source.path(),
                "content", source.content()
        )).toList();
    }

    private String shortenedLine(String line) {
        return line.length() <= 300 ? line : line.substring(0, 300) + " [line truncated]";
    }

    public record SourceFile(String path, String content) {
    }

    public record AnalysisContext(
            String json,
            List<SourceFile> sourceFiles,
            List<Map<String, Object>> changes
    ) {
    }

    public record MergeContext(String json, String path) {
    }

    private record WorkingFile(String hash, String text) {
    }
}
