package com.versionx.service;

import com.versionx.dto.ConflictResolutionRequest;
import com.versionx.dto.MergeConflictResponse;
import com.versionx.dto.MergeRequest;
import com.versionx.dto.MergeResultResponse;
import com.versionx.dto.PendingMergeResponse;
import com.versionx.entity.Branch;
import com.versionx.entity.PendingMerge;
import com.versionx.entity.PendingMergeFile;
import com.versionx.entity.Project;
import com.versionx.entity.SnapshotFile;
import com.versionx.entity.VersionCommit;
import com.versionx.exception.ResourceConflictException;
import com.versionx.exception.ResourceNotFoundException;
import com.versionx.exception.StorageException;
import com.versionx.exception.UnrelatedHistoryException;
import com.versionx.repository.BranchRepository;
import com.versionx.repository.PendingMergeFileRepository;
import com.versionx.repository.PendingMergeRepository;
import com.versionx.repository.SnapshotFileRepository;
import com.versionx.repository.VersionCommitRepository;
import com.versionx.util.RelativePath;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

@Service
public class MergeService {

    private final BranchRepository branchRepository;
    private final VersionCommitRepository commitRepository;
    private final SnapshotFileRepository snapshotFileRepository;
    private final PendingMergeRepository pendingMergeRepository;
    private final PendingMergeFileRepository pendingMergeFileRepository;
    private final BranchService branchService;
    private final CommitGraphService graphService;
    private final SnapshotStorageService snapshotStorageService;
    private final ProjectOperationLock operationLock;
    private final ThreeWayTextMerger textMerger = new ThreeWayTextMerger();
    private final TransactionTemplate transactionTemplate;

    public MergeService(
            BranchRepository branchRepository,
            VersionCommitRepository commitRepository,
            SnapshotFileRepository snapshotFileRepository,
            PendingMergeRepository pendingMergeRepository,
            PendingMergeFileRepository pendingMergeFileRepository,
            BranchService branchService,
            CommitGraphService graphService,
            SnapshotStorageService snapshotStorageService,
            ProjectOperationLock operationLock,
            PlatformTransactionManager transactionManager
    ) {
        this.branchRepository = branchRepository;
        this.commitRepository = commitRepository;
        this.snapshotFileRepository = snapshotFileRepository;
        this.pendingMergeRepository = pendingMergeRepository;
        this.pendingMergeFileRepository = pendingMergeFileRepository;
        this.branchService = branchService;
        this.graphService = graphService;
        this.snapshotStorageService = snapshotStorageService;
        this.operationLock = operationLock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional
    public MergeResultResponse merge(Long projectId, String targetBranchId, MergeRequest request) {
        return operationLock.execute(projectId, () -> {
            Project project = branchService.requireProject(projectId);
            branchService.ensureDefaultBranch(project);
            Branch target = branchService.requireBranch(projectId, targetBranchId);
            Branch source = branchService.requireBranch(projectId, request.sourceBranchId());
            if (source.getBranchId().equals(target.getBranchId())) {
                throw new ResourceConflictException("A branch cannot be merged into itself");
            }
            if (!target.getBranchId().equals(project.getActiveBranchId())) {
                throw new ResourceConflictException("Check out the target branch before merging into it");
            }
            if (pendingMergeRepository.existsByTargetBranchBranchId(targetBranchId)) {
                throw new ResourceConflictException("Resolve the existing pending merge before starting another");
            }
            branchService.ensureWorkspaceClean(projectId, target.getHeadCommit());

            VersionCommit sourceHead = source.getHeadCommit();
            VersionCommit targetHead = target.getHeadCommit();
            if (sourceHead == null || sameCommit(sourceHead, targetHead)
                    || graphService.isAncestor(sourceHead.getCommitId(), id(targetHead), projectId)) {
                return result("ALREADY_UP_TO_DATE", null, source, target, null, null, List.of());
            }

            if (targetHead == null
                    || graphService.isAncestor(targetHead.getCommitId(), sourceHead.getCommitId(), projectId)) {
                return fastForward(projectId, source, target);
            }

            VersionCommit base = graphService.bestCommonAncestor(targetHead, sourceHead, projectId);
            if (base == null) throw new UnrelatedHistoryException();
            Map<String, byte[]> baseFiles = readCommitFiles(projectId, base);
            Map<String, byte[]> sourceFiles = readCommitFiles(projectId, sourceHead);
            Map<String, byte[]> targetFiles = readCommitFiles(projectId, targetHead);
            TreeSet<String> paths = new TreeSet<>();
            paths.addAll(baseFiles.keySet());
            paths.addAll(sourceFiles.keySet());
            paths.addAll(targetFiles.keySet());

            Map<String, MergeFileResult> merged = new LinkedHashMap<>();
            List<MergeConflictResponse> conflicts = new ArrayList<>();
            for (String path : paths) {
                MergeFileResult fileResult = mergeFile(
                        baseFiles.get(path),
                        sourceFiles.get(path),
                        targetFiles.get(path)
                );
                merged.put(path, fileResult);
                if (fileResult.conflictType() != null) {
                    conflicts.add(conflictResponse(
                            path,
                            fileResult.conflictType(),
                            baseFiles.get(path),
                            sourceFiles.get(path),
                            targetFiles.get(path),
                            false,
                            null
                    ));
                }
            }

            if (!conflicts.isEmpty()) {
                PendingMerge pending = persistPendingMerge(
                        projectId, source, target, base, sourceHead, targetHead,
                        request.message(), request.author(), merged
                );
                return result(
                        "CONFLICTS",
                        pending.getPendingMergeId(),
                        source,
                        target,
                        base,
                        null,
                        conflicts
                );
            }

            Map<String, byte[]> contents = contentsFromResults(merged);
            String mergeCommitId = createMergeCommit(
                    projectId, source, target, base, sourceHead, targetHead,
                    request.message(), request.author(), contents
            );
            return result("MERGED", null, source, target, base, mergeCommitId, List.of());
        });
    }

    @Transactional(readOnly = true)
    public PendingMergeResponse conflicts(Long projectId, String branchId) {
        branchService.requireProject(projectId);
        Branch branch = branchService.requireBranch(projectId, branchId);
        PendingMerge pending = pendingMergeRepository.findByTargetBranchBranchIdAndProjectId(branchId, projectId)
                .orElse(null);
        if (pending == null) {
            return new PendingMergeResponse(false, null, null, branchId, null, 0, List.of());
        }
        List<MergeConflictResponse> conflicts = pendingConflicts(pending);
        long unresolved = pendingMergeFileRepository
                .countByPendingMergePendingMergeIdAndConflictTrueAndResolvedFalse(pending.getPendingMergeId());
        return new PendingMergeResponse(
                true,
                pending.getPendingMergeId(),
                pending.getSourceBranch().getBranchId(),
                pending.getTargetBranch().getBranchId(),
                id(pending.getBaseCommit()),
                Math.toIntExact(unresolved),
                conflicts
        );
    }

    public MergeResultResponse resolveConflict(
            Long projectId,
            String branchId,
            ConflictResolutionRequest request
    ) {
        return operationLock.execute(projectId, () -> {
            ResolutionProgress progress = transactionTemplate.execute(status -> {
                branchService.requireProject(projectId);
                Branch target = branchService.requireBranch(projectId, branchId);
                PendingMerge pending = pendingMergeRepository
                        .findByTargetBranchBranchIdAndProjectId(branchId, projectId)
                        .orElseThrow(() -> new ResourceNotFoundException("No pending merge exists for this branch"));
                if (!branchId.equals(target.getProject().getActiveBranchId())) {
                    throw new ResourceConflictException("Check out the target branch before resolving conflicts");
                }
                if (!java.util.Objects.equals(id(target.getHeadCommit()), id(pending.getTargetHead()))) {
                    throw new ResourceConflictException("Target branch HEAD changed while merge conflicts were pending");
                }
                branchService.ensureWorkspaceClean(projectId, pending.getTargetHead());

                String path = RelativePath.normalize(request.path());
                PendingMergeFile pendingFile = pendingMergeFileRepository
                        .findByPendingMergePendingMergeIdAndRelativePath(pending.getPendingMergeId(), path)
                        .orElseThrow(() -> new ResourceNotFoundException("No merge conflict exists for " + path));
                if (!pendingFile.isConflict()) {
                    throw new ResourceConflictException("File does not require conflict resolution");
                }
                byte[] resolvedContent = resolveContent(pending, path, request);
                String strategy = request.strategy().trim().toUpperCase(java.util.Locale.ROOT);
                pendingFile.resolve(strategy, resolvedContent);
                pendingMergeFileRepository.saveAndFlush(pendingFile);

                long unresolved = pendingMergeFileRepository
                        .countByPendingMergePendingMergeIdAndConflictTrueAndResolvedFalse(pending.getPendingMergeId());
                MergeResultResponse response = unresolved > 0
                        ? result(
                                "CONFLICTS",
                                pending.getPendingMergeId(),
                                pending.getSourceBranch(),
                                pending.getTargetBranch(),
                                pending.getBaseCommit(),
                                null,
                                pendingConflicts(pending)
                        )
                        : null;
                return new ResolutionProgress(
                        pending.getPendingMergeId(),
                        pending.getSourceBranch().getBranchId(),
                        pending.getTargetBranch().getBranchId(),
                        id(pending.getBaseCommit()),
                        response
                );
            });
            if (progress == null) throw new StorageException("Unable to record conflict resolution");
            if (progress.response() != null) return progress.response();

            String mergeCommitId = finalizePendingMerge(progress.pendingMergeId());
            return new MergeResultResponse(
                    "MERGED",
                    null,
                    progress.sourceBranchId(),
                    progress.targetBranchId(),
                    progress.baseCommitId(),
                    mergeCommitId,
                    List.of()
            );
        });
    }

    private MergeResultResponse fastForward(Long projectId, Branch source, Branch target) {
        List<SnapshotFile> targetOldFiles = branchService.filesFor(target.getHeadCommit());
        List<SnapshotFile> sourceFiles = branchService.filesFor(source.getHeadCommit());
        try {
            snapshotStorageService.restore(projectId, sourceFiles);
            transactionTemplate.executeWithoutResult(status -> {
                Branch managedTarget = branchService.requireBranch(projectId, target.getBranchId());
                managedTarget.moveHead(source.getHeadCommit());
                branchRepositoryFlush(managedTarget);
            });
        } catch (RuntimeException exception) {
            try {
                snapshotStorageService.restore(projectId, targetOldFiles);
            } catch (RuntimeException rollbackException) {
                exception.addSuppressed(rollbackException);
            }
            throw exception;
        }
        return result("FAST_FORWARD", null, source, target, null, null, List.of());
    }

    private void branchRepositoryFlush(Branch branch) {
        branchRepository.saveAndFlush(branch);
    }

    private PendingMerge persistPendingMerge(
            Long projectId,
            Branch source,
            Branch target,
            VersionCommit base,
            VersionCommit sourceHead,
            VersionCommit targetHead,
            String message,
            String author,
            Map<String, MergeFileResult> results
    ) {
        return transactionTemplate.execute(status -> {
            Project project = branchService.requireProject(projectId);
            Branch managedSource = branchService.requireBranch(projectId, source.getBranchId());
            Branch managedTarget = branchService.requireBranch(projectId, target.getBranchId());
            PendingMerge pending = pendingMergeRepository.saveAndFlush(new PendingMerge(
                    project, managedSource, managedTarget, base, sourceHead, targetHead,
                    message.trim(), normalizeAuthor(author)
            ));
            List<PendingMergeFile> files = results.entrySet().stream()
                    .map(entry -> new PendingMergeFile(
                            pending,
                            entry.getKey(),
                            entry.getValue().content(),
                            entry.getValue().conflictType() != null,
                            entry.getValue().conflictType()
                    ))
                    .toList();
            pendingMergeFileRepository.saveAllAndFlush(files);
            return pending;
        });
    }

    private String createMergeCommit(
            Long projectId,
            Branch source,
            Branch target,
            VersionCommit base,
            VersionCommit sourceHead,
            VersionCommit targetHead,
            String message,
            String author,
            Map<String, byte[]> contents
    ) {
        String commitId = UUID.randomUUID().toString();
        SnapshotStorageService.CapturedSnapshot snapshot = snapshotStorageService
                .captureContents(projectId, commitId, contents);
        try {
            transactionTemplate.executeWithoutResult(status -> {
                Project project = branchService.requireProject(projectId);
                Branch managedTarget = branchService.requireBranch(projectId, target.getBranchId());
                Branch managedSource = branchService.requireBranch(projectId, source.getBranchId());
                requireSameHeads(managedTarget, managedSource, targetHead, sourceHead);
                VersionCommit mergeCommit = commitRepository.saveAndFlush(new VersionCommit(
                        project,
                        commitId,
                        message.trim(),
                        normalizeAuthor(author),
                        snapshot.snapshotHash(),
                        managedTarget.getHeadCommit(),
                        managedSource.getHeadCommit()
                ));
                List<SnapshotFile> persistedFiles = snapshot.files().stream()
                        .map(file -> new SnapshotFile(
                                mergeCommit,
                                file.relativePath(),
                                file.contentHash(),
                                file.storagePath(),
                                file.size()
                        ))
                        .toList();
                snapshotFileRepository.saveAllAndFlush(persistedFiles);
                snapshotStorageService.restore(projectId, persistedFiles);
                managedTarget.moveHead(mergeCommit);
                branchRepositoryFlush(managedTarget);
            });
            return commitId;
        } catch (RuntimeException exception) {
            rollbackWorkspace(projectId, targetHead, exception);
            snapshotStorageService.removeSnapshot(snapshot.directory());
            throw exception;
        }
    }

    private String finalizePendingMerge(String pendingMergeId) {
        String commitId = UUID.randomUUID().toString();
        java.util.concurrent.atomic.AtomicReference<SnapshotStorageService.CapturedSnapshot> snapshotReference =
                new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<Long> projectIdReference = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<VersionCommit> oldHeadReference = new java.util.concurrent.atomic.AtomicReference<>();
        try {
            return transactionTemplate.execute(status -> {
                PendingMerge managedPending = pendingMergeRepository.findById(pendingMergeId)
                        .orElseThrow(() -> new ResourceNotFoundException("Pending merge no longer exists"));
                Long projectId = managedPending.getProject().getId();
                projectIdReference.set(projectId);
                Branch managedTarget = branchService.requireBranch(projectId, managedPending.getTargetBranch().getBranchId());
                Branch managedSource = branchService.requireBranch(projectId, managedPending.getSourceBranch().getBranchId());
                VersionCommit targetHead = managedPending.getTargetHead();
                VersionCommit sourceHead = managedPending.getSourceHead();
                oldHeadReference.set(targetHead);
                requireSameHeads(managedTarget, managedSource, targetHead, sourceHead);
                if (!managedTarget.getBranchId().equals(managedTarget.getProject().getActiveBranchId())) {
                    throw new ResourceConflictException("Check out the target branch before completing the merge");
                }
                branchService.ensureWorkspaceClean(projectId, targetHead);
                if (pendingMergeFileRepository.countByPendingMergePendingMergeIdAndConflictTrueAndResolvedFalse(
                        pendingMergeId) > 0) {
                    throw new ResourceConflictException("All conflicts must be resolved before completing the merge");
                }
                Map<String, byte[]> merged = new LinkedHashMap<>();
                for (PendingMergeFile file : pendingMergeFileRepository
                        .findAllByPendingMergePendingMergeIdOrderByRelativePathAsc(pendingMergeId)) {
                    byte[] content = file.getResolvedContent();
                    if (content != null) merged.put(file.getRelativePath(), content);
                }
                SnapshotStorageService.CapturedSnapshot snapshot = snapshotStorageService
                        .captureContents(projectId, commitId, merged);
                snapshotReference.set(snapshot);
                Project project = branchService.requireProject(projectId);
                VersionCommit mergeCommit = commitRepository.saveAndFlush(new VersionCommit(
                        project,
                        commitId,
                        managedPending.getMessage(),
                        managedPending.getAuthor(),
                        snapshot.snapshotHash(),
                        managedTarget.getHeadCommit(),
                        managedSource.getHeadCommit()
                ));
                List<SnapshotFile> persistedFiles = snapshot.files().stream()
                        .map(file -> new SnapshotFile(
                                mergeCommit,
                                file.relativePath(),
                                file.contentHash(),
                                file.storagePath(),
                                file.size()
                        ))
                        .toList();
                snapshotFileRepository.saveAllAndFlush(persistedFiles);
                snapshotStorageService.restore(projectId, persistedFiles);
                managedTarget.moveHead(mergeCommit);
                branchRepositoryFlush(managedTarget);
                pendingMergeRepository.delete(managedPending);
                pendingMergeRepository.flush();
                return commitId;
            });
        } catch (RuntimeException exception) {
            if (projectIdReference.get() != null && oldHeadReference.get() != null) {
                rollbackWorkspace(projectIdReference.get(), oldHeadReference.get(), exception);
            }
            if (snapshotReference.get() != null) {
                snapshotStorageService.removeSnapshot(snapshotReference.get().directory());
            }
            throw exception;
        }
    }

    private void requireSameHeads(
            Branch target,
            Branch source,
            VersionCommit expectedTarget,
            VersionCommit expectedSource
    ) {
        if (!java.util.Objects.equals(id(expectedTarget), id(target.getHeadCommit()))
                || !java.util.Objects.equals(id(expectedSource), id(source.getHeadCommit()))) {
            throw new ResourceConflictException("A branch HEAD changed during the merge operation");
        }
    }

    private void rollbackWorkspace(Long projectId, VersionCommit oldHead, RuntimeException original) {
        try {
            snapshotStorageService.restore(projectId, branchService.filesFor(oldHead));
        } catch (RuntimeException rollbackException) {
            original.addSuppressed(rollbackException);
        }
    }

    private byte[] resolveContent(PendingMerge pending, String path, ConflictResolutionRequest request) {
        String strategy = request.strategy().trim().toUpperCase(java.util.Locale.ROOT);
        if ("SOURCE".equals(strategy)) {
            return contentAt(pending.getSourceHead(), path);
        }
        if ("TARGET".equals(strategy)) {
            return contentAt(pending.getTargetHead(), path);
        }
        if (!"MANUAL".equals(strategy)) {
            throw new ResourceConflictException("Resolution strategy must be SOURCE, TARGET, or MANUAL");
        }
        if (request.content() == null) {
            throw new ResourceConflictException("Manual resolution requires content");
        }
        return request.content().getBytes(StandardCharsets.UTF_8);
    }

    private List<MergeConflictResponse> pendingConflicts(PendingMerge pending) {
        Map<String, SnapshotFile> base = filesByPath(pending.getBaseCommit());
        Map<String, SnapshotFile> source = filesByPath(pending.getSourceHead());
        Map<String, SnapshotFile> target = filesByPath(pending.getTargetHead());
        List<MergeConflictResponse> conflicts = new ArrayList<>();
        for (PendingMergeFile file : pendingMergeFileRepository
                .findAllByPendingMergePendingMergeIdOrderByRelativePathAsc(pending.getPendingMergeId())) {
            if (!file.isConflict()) continue;
            conflicts.add(conflictResponse(
                    file.getRelativePath(),
                    file.getConflictType(),
                    contentFor(base.get(file.getRelativePath())),
                    contentFor(source.get(file.getRelativePath())),
                    contentFor(target.get(file.getRelativePath())),
                    file.isResolved(),
                    file.getResolutionStrategy()
            ));
        }
        return List.copyOf(conflicts);
    }

    private Map<String, byte[]> readCommitFiles(Long projectId, VersionCommit commit) {
        if (commit == null) return Map.of();
        snapshotStorageService.requireSnapshot(projectId, commit.getCommitId());
        Map<String, byte[]> contents = new LinkedHashMap<>();
        for (SnapshotFile file : snapshotFileRepository
                .findAllByVersionCommitCommitIdOrderByRelativePathAsc(commit.getCommitId())) {
            contents.put(RelativePath.normalize(file.getRelativePath()), snapshotStorageService.readSnapshotFile(file));
        }
        return contents;
    }

    private Map<String, SnapshotFile> filesByPath(VersionCommit commit) {
        Map<String, SnapshotFile> result = new HashMap<>();
        if (commit == null) return result;
        for (SnapshotFile file : snapshotFileRepository
                .findAllByVersionCommitCommitIdOrderByRelativePathAsc(commit.getCommitId())) {
            result.put(RelativePath.normalize(file.getRelativePath()), file);
        }
        return result;
    }

    private byte[] contentAt(VersionCommit commit, String path) {
        SnapshotFile file = filesByPath(commit).get(path);
        return file == null ? null : snapshotStorageService.readSnapshotFile(file);
    }

    private byte[] contentFor(SnapshotFile file) {
        return file == null ? null : snapshotStorageService.readSnapshotFile(file);
    }

    private MergeFileResult mergeFile(byte[] base, byte[] source, byte[] target) {
        if (sameBytes(source, target)) return new MergeFileResult(source, null);
        if (sameBytes(source, base)) return new MergeFileResult(target, null);
        if (sameBytes(target, base)) return new MergeFileResult(source, null);

        if (base == null) return new MergeFileResult(null, "ADD_ADD");
        if (source == null) return new MergeFileResult(null, "DELETE_MODIFY_SOURCE_DELETED");
        if (target == null) return new MergeFileResult(null, "DELETE_MODIFY_TARGET_DELETED");

        String baseText = decodeUtf8(base);
        String sourceText = decodeUtf8(source);
        String targetText = decodeUtf8(target);
        if (baseText == null || sourceText == null || targetText == null) {
            return new MergeFileResult(null, "BINARY_CONTENT");
        }
        ThreeWayTextMerger.MergeTextResult textResult = textMerger.merge(baseText, sourceText, targetText);
        if (!textResult.successful()) return new MergeFileResult(null, "TEXT_OVERLAP");
        return new MergeFileResult(textResult.content().getBytes(StandardCharsets.UTF_8), null);
    }

    private boolean sameBytes(byte[] first, byte[] second) {
        if (first == null || second == null) return first == second;
        return java.util.Arrays.equals(first, second);
    }

    private String decodeUtf8(byte[] content) {
        if (content == null) return null;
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

    private MergeConflictResponse conflictResponse(
            String path,
            String conflictType,
            byte[] base,
            byte[] source,
            byte[] target,
            boolean resolved,
            String strategy
    ) {
        boolean binary = decodeUtf8(base) == null && base != null
                || decodeUtf8(source) == null && source != null
                || decodeUtf8(target) == null && target != null;
        return new MergeConflictResponse(
                path,
                conflictType,
                decodeUtf8(base),
                decodeUtf8(source),
                decodeUtf8(target),
                binary,
                resolved,
                strategy
        );
    }

    private Map<String, byte[]> contentsFromResults(Map<String, MergeFileResult> results) {
        Map<String, byte[]> contents = new LinkedHashMap<>();
        results.forEach((path, result) -> {
            if (result.content() != null) contents.put(path, result.content());
        });
        return contents;
    }

    private MergeResultResponse result(
            String status,
            String pendingId,
            Branch source,
            Branch target,
            VersionCommit base,
            String mergeCommitId,
            List<MergeConflictResponse> conflicts
    ) {
        return new MergeResultResponse(
                status,
                pendingId,
                source.getBranchId(),
                target.getBranchId(),
                id(base),
                mergeCommitId,
                List.copyOf(conflicts)
        );
    }

    private String normalizeAuthor(String author) {
        return author == null || author.isBlank() ? null : author.trim();
    }

    private String id(VersionCommit commit) {
        return commit == null ? null : commit.getCommitId();
    }

    private boolean sameCommit(VersionCommit first, VersionCommit second) {
        return first != null && second != null && first.getCommitId().equals(second.getCommitId());
    }

    private record MergeFileResult(byte[] content, String conflictType) {
    }

    private record ResolutionProgress(
            String pendingMergeId,
            String sourceBranchId,
            String targetBranchId,
            String baseCommitId,
            MergeResultResponse response
    ) {
    }
}
