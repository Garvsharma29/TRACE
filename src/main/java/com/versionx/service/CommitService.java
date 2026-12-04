package com.versionx.service;

import com.versionx.dto.CommitComparisonResponse;
import com.versionx.dto.CommitDetailResponse;
import com.versionx.dto.CommitFileResponse;
import com.versionx.dto.CommitGraphResponse;
import com.versionx.dto.CommitRequest;
import com.versionx.dto.CommitSummaryResponse;
import com.versionx.dto.FileChangeType;
import com.versionx.dto.FileDifferenceResponse;
import com.versionx.dto.RestoreResponse;
import com.versionx.entity.Project;
import com.versionx.entity.SnapshotFile;
import com.versionx.entity.VersionCommit;
import com.versionx.entity.Branch;
import com.versionx.exception.ProjectNotFoundException;
import com.versionx.exception.ResourceNotFoundException;
import com.versionx.exception.StorageException;
import com.versionx.repository.ProjectRepository;
import com.versionx.repository.SnapshotFileRepository;
import com.versionx.repository.VersionCommitRepository;
import com.versionx.repository.BranchRepository;
import com.versionx.repository.PendingMergeRepository;
import com.versionx.util.RelativePath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class CommitService {

    private static final Logger LOGGER = LoggerFactory.getLogger(CommitService.class);
    private static final long MAX_DIFF_MATRIX_CELLS = 1_000_000;

    private final ProjectRepository projectRepository;
    private final VersionCommitRepository commitRepository;
    private final SnapshotFileRepository snapshotFileRepository;
    private final WorkspaceService workspaceService;
    private final SnapshotStorageService snapshotStorageService;
    private final ProjectOperationLock operationLock;
    private final BranchService branchService;
    private final CommitGraphService commitGraphService;
    private final BranchRepository branchRepository;
    private final PendingMergeRepository pendingMergeRepository;
    private final TransactionTemplate transactionTemplate;

    public CommitService(
            ProjectRepository projectRepository,
            VersionCommitRepository commitRepository,
            SnapshotFileRepository snapshotFileRepository,
            WorkspaceService workspaceService,
            SnapshotStorageService snapshotStorageService,
            ProjectOperationLock operationLock,
            BranchService branchService,
            CommitGraphService commitGraphService,
            BranchRepository branchRepository,
            PendingMergeRepository pendingMergeRepository,
            PlatformTransactionManager transactionManager
    ) {
        this.projectRepository = projectRepository;
        this.commitRepository = commitRepository;
        this.snapshotFileRepository = snapshotFileRepository;
        this.workspaceService = workspaceService;
        this.snapshotStorageService = snapshotStorageService;
        this.operationLock = operationLock;
        this.branchService = branchService;
        this.commitGraphService = commitGraphService;
        this.branchRepository = branchRepository;
        this.pendingMergeRepository = pendingMergeRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public CommitDetailResponse create(Long projectId, CommitRequest request) {
        return operationLock.execute(projectId, () -> {
            CommitContext context = transactionTemplate.execute(status -> {
                Project project = projectRepository.findById(projectId)
                        .orElseThrow(() -> new ProjectNotFoundException(projectId));
                Branch branch = branchService.activeBranch(project);
                if (pendingMergeRepository.existsByTargetBranchBranchId(branch.getBranchId())) {
                    throw new com.versionx.exception.ResourceConflictException(
                            "Resolve the pending merge before creating a commit"
                    );
                }
                return new CommitContext(branch.getBranchId(), branch.getHeadCommit() == null
                        ? null : branch.getHeadCommit().getCommitId());
            });
            if (context == null) throw new StorageException("Unable to load current branch");
            String commitId = UUID.randomUUID().toString();
            SnapshotStorageService.CapturedSnapshot snapshot = snapshotStorageService.capture(projectId, commitId);
            try {
                CommitDetailResponse response = transactionTemplate.execute(status -> {
                    Project project = projectRepository.findById(projectId)
                            .orElseThrow(() -> new ProjectNotFoundException(projectId));
                    Branch branch = branchRepository.findByBranchIdAndProjectId(context.branchId(), projectId)
                            .orElseThrow(() -> new com.versionx.exception.BranchNotFoundException(context.branchId()));
                    String currentHeadId = branch.getHeadCommit() == null ? null : branch.getHeadCommit().getCommitId();
                    if (!branch.getBranchId().equals(project.getActiveBranchId())
                            || !java.util.Objects.equals(context.headCommitId(), currentHeadId)
                            || pendingMergeRepository.existsByTargetBranchBranchId(branch.getBranchId())) {
                        throw new com.versionx.exception.ResourceConflictException(
                                "The active branch changed while the commit was being created"
                        );
                    }
                    VersionCommit commit = commitRepository.saveAndFlush(new VersionCommit(
                            project,
                            commitId,
                            request.message().trim(),
                            normalizeAuthor(request.author()),
                            snapshot.snapshotHash(),
                            branch.getHeadCommit(),
                            null
                    ));
                    List<SnapshotFile> snapshotFiles = snapshot.files().stream()
                            .map(file -> new SnapshotFile(
                                    commit,
                                    file.relativePath(),
                                    file.contentHash(),
                                    file.storagePath(),
                                    file.size()
                            ))
                            .toList();
                    snapshotFileRepository.saveAllAndFlush(snapshotFiles);
                    branch.moveHead(commit);
                    branchRepository.saveAndFlush(branch);
                    return toDetail(commit, snapshot.files().stream()
                            .map(file -> new CommitFileResponse(file.relativePath(), file.contentHash(), file.size()))
                            .toList());
                });
                if (response == null) {
                    throw new StorageException("Commit transaction completed without a result");
                }
                LOGGER.info("Created commit {} for project {} with {} files",
                        commitId, projectId, snapshot.files().size());
                return response;
            } catch (RuntimeException exception) {
                try {
                    snapshotStorageService.removeSnapshot(snapshot.directory());
                } catch (RuntimeException cleanupException) {
                    exception.addSuppressed(cleanupException);
                }
                throw exception;
            }
        });
    }

    @Transactional(readOnly = true)
    public List<CommitSummaryResponse> history(Long projectId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ProjectNotFoundException(projectId));
        Branch branch = branchService.activeBranch(project);
        return commitGraphService.reachableCommits(
                        branch.getHeadCommit() == null ? null : branch.getHeadCommit().getCommitId(),
                        projectId
                ).stream()
                .map(this::toSummary)
                .toList();
    }

    @Transactional(readOnly = true)
    public CommitGraphResponse graph(Long projectId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ProjectNotFoundException(projectId));
        List<Branch> branches = branchRepository.findAllByProjectIdOrderByNameAsc(projectId);
        List<CommitSummaryResponse> commits = commitGraphService.reachableCommitsFromHeads(
                        branches.stream()
                                .map(branch -> branch.getHeadCommit() == null
                                        ? null : branch.getHeadCommit().getCommitId())
                                .toList(),
                        projectId
                ).stream()
                .map(this::toSummary)
                .toList();
        return new CommitGraphResponse(
                project.getActiveBranchId(),
                branches.stream()
                        .map(branch -> com.versionx.dto.BranchResponse.from(branch, project.getActiveBranchId()))
                        .toList(),
                commits
        );
    }

    @Transactional(readOnly = true)
    public CommitDetailResponse detail(Long projectId, String commitId) {
        VersionCommit commit = findCommit(projectId, commitId);
        snapshotStorageService.requireSnapshot(projectId, commit.getCommitId());
        List<SnapshotFile> files = snapshotFileRepository
                .findAllByVersionCommitCommitIdOrderByRelativePathAsc(commit.getCommitId());
        List<CommitFileResponse> manifest = files.stream()
                .map(file -> new CommitFileResponse(file.getRelativePath(), file.getContentHash(), file.getSize()))
                .toList();
        return toDetail(commit, manifest);
    }

    public RestoreResponse restore(Long projectId, String commitId) {
        return operationLock.execute(projectId, () -> {
            VersionCommit commit = findCommit(projectId, commitId);
            snapshotStorageService.requireSnapshot(projectId, commit.getCommitId());
            List<SnapshotFile> files = snapshotFileRepository
                    .findAllByVersionCommitCommitIdOrderByRelativePathAsc(commit.getCommitId());
            snapshotStorageService.restore(projectId, files);
            LOGGER.info("Restored commit {} into workspace for project {}", commitId, projectId);
            return new RestoreResponse(commitId, "RESTORED");
        });
    }

    @Transactional(readOnly = true)
    public CommitComparisonResponse compare(Long projectId, String fromCommitId, String toCommitId) {
        requireProject(projectId);
        VersionCommit fromCommit = findCommit(projectId, fromCommitId);
        VersionCommit toCommit = findCommit(projectId, toCommitId);
        snapshotStorageService.requireSnapshot(projectId, fromCommit.getCommitId());
        snapshotStorageService.requireSnapshot(projectId, toCommit.getCommitId());
        Map<String, SnapshotFile> fromFiles = filesByPath(fromCommitId);
        Map<String, SnapshotFile> toFiles = filesByPath(toCommitId);
        List<String> allPaths = new ArrayList<>(fromFiles.keySet());
        toFiles.keySet().stream().filter(path -> !fromFiles.containsKey(path)).forEach(allPaths::add);
        allPaths.sort(Comparator.naturalOrder());

        List<FileDifferenceResponse> differences = new ArrayList<>();
        for (String path : allPaths) {
            SnapshotFile oldFile = fromFiles.get(path);
            SnapshotFile newFile = toFiles.get(path);
            if (oldFile == null) {
                differences.add(new FileDifferenceResponse(
                        path, FileChangeType.ADDED, null, newFile.getContentHash(), List.of()
                ));
            } else if (newFile == null) {
                differences.add(new FileDifferenceResponse(
                        path, FileChangeType.DELETED, oldFile.getContentHash(), null, List.of()
                ));
            } else if (oldFile.getContentHash().equals(newFile.getContentHash())) {
                differences.add(new FileDifferenceResponse(
                        path, FileChangeType.UNCHANGED, oldFile.getContentHash(), newFile.getContentHash(), List.of()
                ));
            } else {
                differences.add(new FileDifferenceResponse(
                        path,
                        FileChangeType.MODIFIED,
                        oldFile.getContentHash(),
                        newFile.getContentHash(),
                        textDiff(oldFile, newFile)
                ));
            }
        }
        return new CommitComparisonResponse(fromCommit.getCommitId(), toCommit.getCommitId(), List.copyOf(differences));
    }

    private List<String> textDiff(SnapshotFile oldFile, SnapshotFile newFile) {
        byte[] oldContent = snapshotStorageService.readSnapshotFile(oldFile);
        byte[] newContent = snapshotStorageService.readSnapshotFile(newFile);
        String oldText = decodeUtf8(oldContent);
        String newText = decodeUtf8(newContent);
        if (oldText == null || newText == null) {
            return List.of();
        }
        return lineDiff(oldText.split("\\R", -1), newText.split("\\R", -1));
    }

    private String decodeUtf8(byte[] content) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content))
                    .toString();
        } catch (CharacterCodingException exception) {
            return null;
        }
    }

    private List<String> lineDiff(String[] oldLines, String[] newLines) {
        if ((long) oldLines.length * newLines.length > MAX_DIFF_MATRIX_CELLS) {
            List<String> replacement = new ArrayList<>(oldLines.length + newLines.length);
            for (String line : oldLines) {
                replacement.add("- " + line);
            }
            for (String line : newLines) {
                replacement.add("+ " + line);
            }
            return List.copyOf(replacement);
        }

        int[][] lcs = new int[oldLines.length + 1][newLines.length + 1];
        for (int oldIndex = oldLines.length - 1; oldIndex >= 0; oldIndex--) {
            for (int newIndex = newLines.length - 1; newIndex >= 0; newIndex--) {
                lcs[oldIndex][newIndex] = oldLines[oldIndex].equals(newLines[newIndex])
                        ? lcs[oldIndex + 1][newIndex + 1] + 1
                        : Math.max(lcs[oldIndex + 1][newIndex], lcs[oldIndex][newIndex + 1]);
            }
        }

        List<String> diff = new ArrayList<>();
        int oldIndex = 0;
        int newIndex = 0;
        while (oldIndex < oldLines.length || newIndex < newLines.length) {
            if (oldIndex < oldLines.length && newIndex < newLines.length
                    && oldLines[oldIndex].equals(newLines[newIndex])) {
                oldIndex++;
                newIndex++;
            } else if (oldIndex < oldLines.length
                    && (newIndex == newLines.length || lcs[oldIndex + 1][newIndex] >= lcs[oldIndex][newIndex + 1])) {
                diff.add("- " + oldLines[oldIndex++]);
            } else {
                diff.add("+ " + newLines[newIndex++]);
            }
        }
        return List.copyOf(diff);
    }

    private Map<String, SnapshotFile> filesByPath(String commitId) {
        Map<String, SnapshotFile> files = new HashMap<>();
        for (SnapshotFile file : snapshotFileRepository
                .findAllByVersionCommitCommitIdOrderByRelativePathAsc(commitId)) {
            files.put(RelativePath.normalize(file.getRelativePath()), file);
        }
        return files;
    }

    private VersionCommit findCommit(Long projectId, String commitId) {
        return commitRepository.findByCommitIdAndProjectId(commitId, projectId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Commit " + commitId + " was not found in project " + projectId
                ));
    }

    private void requireProject(Long projectId) {
        if (!projectRepository.existsById(projectId)) {
            throw new ProjectNotFoundException(projectId);
        }
    }

    private CommitDetailResponse toDetail(VersionCommit commit, List<CommitFileResponse> files) {
        return new CommitDetailResponse(
                commit.getCommitId(),
                commit.getCommitMessage(),
                commit.getAuthor(),
                commit.getCreatedAt(),
                commit.getSnapshotHash(),
                commit.getFirstParent() == null ? null : commit.getFirstParent().getCommitId(),
                commit.getSecondParent() == null ? null : commit.getSecondParent().getCommitId(),
                List.copyOf(files)
        );
    }

    private CommitSummaryResponse toSummary(VersionCommit commit) {
        return new CommitSummaryResponse(
                commit.getCommitId(),
                commit.getCommitMessage(),
                commit.getAuthor(),
                commit.getCreatedAt(),
                commit.getSnapshotHash(),
                snapshotFileRepository.countByVersionCommitId(commit.getId()),
                commit.getFirstParent() == null ? null : commit.getFirstParent().getCommitId(),
                commit.getSecondParent() == null ? null : commit.getSecondParent().getCommitId()
        );
    }

    private String normalizeAuthor(String author) {
        return author == null || author.isBlank() ? null : author.trim();
    }

    private record CommitContext(String branchId, String headCommitId) {
    }
}
