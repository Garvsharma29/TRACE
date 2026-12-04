package com.versionx.service;

import com.versionx.dto.BranchCheckoutResponse;
import com.versionx.dto.BranchRequest;
import com.versionx.dto.BranchResponse;
import com.versionx.entity.Branch;
import com.versionx.entity.Project;
import com.versionx.entity.SnapshotFile;
import com.versionx.entity.VersionCommit;
import com.versionx.exception.BranchNotFoundException;
import com.versionx.exception.ProjectNotFoundException;
import com.versionx.exception.ResourceConflictException;
import com.versionx.repository.BranchRepository;
import com.versionx.repository.PendingMergeRepository;
import com.versionx.repository.ProjectRepository;
import com.versionx.repository.SnapshotFileRepository;
import com.versionx.repository.VersionCommitRepository;
import com.versionx.util.RelativePath;
import com.versionx.util.Sha256;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class BranchService {

    private static final Pattern VALID_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._/-]{0,119}");

    private final ProjectRepository projectRepository;
    private final BranchRepository branchRepository;
    private final VersionCommitRepository commitRepository;
    private final SnapshotFileRepository snapshotFileRepository;
    private final PendingMergeRepository pendingMergeRepository;
    private final WorkspaceService workspaceService;
    private final SnapshotStorageService snapshotStorageService;
    private final ProjectOperationLock operationLock;
    private final TransactionTemplate transactionTemplate;

    public BranchService(
            ProjectRepository projectRepository,
            BranchRepository branchRepository,
            VersionCommitRepository commitRepository,
            SnapshotFileRepository snapshotFileRepository,
            PendingMergeRepository pendingMergeRepository,
            WorkspaceService workspaceService,
            SnapshotStorageService snapshotStorageService,
            ProjectOperationLock operationLock,
            PlatformTransactionManager transactionManager
    ) {
        this.projectRepository = projectRepository;
        this.branchRepository = branchRepository;
        this.commitRepository = commitRepository;
        this.snapshotFileRepository = snapshotFileRepository;
        this.pendingMergeRepository = pendingMergeRepository;
        this.workspaceService = workspaceService;
        this.snapshotStorageService = snapshotStorageService;
        this.operationLock = operationLock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional
    public Branch ensureDefaultBranch(Project project) {
        Branch defaultBranch = branchRepository.findFirstByProjectIdAndDefaultBranchTrue(project.getId())
                .orElseGet(() -> branchRepository.save(new Branch(project, "main", null, true)));
        if (project.getActiveBranchId() == null
                || branchRepository.findByBranchIdAndProjectId(project.getActiveBranchId(), project.getId()).isEmpty()) {
            project.setActiveBranchId(defaultBranch.getBranchId());
        }
        return defaultBranch;
    }

    @Transactional
    public void ensureDefaultsForExistingProjects() {
        for (Project project : projectRepository.findAll()) ensureDefaultBranch(project);
    }

    @Transactional
    public List<BranchResponse> list(Long projectId) {
        return operationLock.execute(projectId, () -> {
            Project project = requireProject(projectId);
            ensureDefaultBranch(project);
            return branchRepository.findAllByProjectIdOrderByNameAsc(projectId).stream()
                    .map(branch -> BranchResponse.from(branch, project.getActiveBranchId()))
                    .toList();
        });
    }

    @Transactional
    public BranchResponse get(Long projectId, String branchId) {
        return operationLock.execute(projectId, () -> {
            Project project = requireProject(projectId);
            ensureDefaultBranch(project);
            return BranchResponse.from(requireBranch(projectId, branchId), project.getActiveBranchId());
        });
    }

    public BranchResponse create(Long projectId, BranchRequest request) {
        return operationLock.execute(projectId, () -> transactionTemplate.execute(status -> {
            Project project = requireProject(projectId);
            ensureDefaultBranch(project);
            String name = request.name().trim();
            validateName(name);
            if (branchRepository.findByProjectIdAndNameIgnoreCase(projectId, name).isPresent()) {
                throw new ResourceConflictException("A branch named '" + name + "' already exists");
            }
            Branch activeBranch = activeBranch(project);
            if (pendingMergeRepository.existsByTargetBranchBranchId(activeBranch.getBranchId())) {
                throw new ResourceConflictException("Resolve the pending merge before creating another branch");
            }
            Branch branch = branchRepository.saveAndFlush(new Branch(
                    project,
                    name,
                    activeBranch.getHeadCommit(),
                    false
            ));
            return BranchResponse.from(branch, project.getActiveBranchId());
        }));
    }

    public void delete(Long projectId, String branchId) {
        operationLock.execute(projectId, () -> {
            transactionTemplate.executeWithoutResult(status -> {
                Project project = requireProject(projectId);
                Branch branch = requireBranch(projectId, branchId);
                if (branch.isDefaultBranch()) {
                    throw new ResourceConflictException("The main branch cannot be deleted");
                }
                if (branch.getBranchId().equals(project.getActiveBranchId())) {
                    throw new ResourceConflictException("The checked-out branch cannot be deleted");
                }
                if (pendingMergeRepository.existsByTargetBranchBranchId(branchId)
                        || pendingMergeRepository.existsBySourceBranchBranchId(branchId)) {
                    throw new ResourceConflictException("A branch participating in a pending merge cannot be deleted");
                }
                branchRepository.delete(branch);
            });
            return null;
        });
    }

    @Transactional
    public BranchCheckoutResponse checkout(Long projectId, String branchId) {
        return operationLock.execute(projectId, () -> {
            Project project = requireProject(projectId);
            ensureDefaultBranch(project);
            Branch destination = requireBranch(projectId, branchId);
            Branch current = activeBranch(project);
            if (current.getBranchId().equals(destination.getBranchId())) {
                return new BranchCheckoutResponse(
                        destination.getBranchId(),
                        destination.getName(),
                        commitId(destination.getHeadCommit()),
                        "ALREADY_CHECKED_OUT"
                );
            }
            if (pendingMergeRepository.existsByTargetBranchBranchId(current.getBranchId())
                    || pendingMergeRepository.existsByTargetBranchBranchId(destination.getBranchId())) {
                throw new ResourceConflictException("Resolve pending merge conflicts before checking out a branch");
            }
            ensureWorkspaceClean(projectId, current.getHeadCommit());

            List<SnapshotFile> previousFiles = filesFor(current.getHeadCommit());
            List<SnapshotFile> nextFiles = filesFor(destination.getHeadCommit());
            snapshotStorageService.restore(projectId, nextFiles);
            try {
                transactionTemplate.executeWithoutResult(status -> {
                    Project managedProject = requireProject(projectId);
                    managedProject.setActiveBranchId(destination.getBranchId());
                });
            } catch (RuntimeException exception) {
                try {
                    snapshotStorageService.restore(projectId, previousFiles);
                } catch (RuntimeException rollbackException) {
                    exception.addSuppressed(rollbackException);
                }
                throw exception;
            }
            return new BranchCheckoutResponse(
                    destination.getBranchId(),
                    destination.getName(),
                    commitId(destination.getHeadCommit()),
                    "CHECKED_OUT"
            );
        });
    }

    public Project requireProject(Long projectId) {
        return projectRepository.findById(projectId).orElseThrow(() -> new ProjectNotFoundException(projectId));
    }

    public Branch requireBranch(Long projectId, String branchId) {
        return branchRepository.findByBranchIdAndProjectId(branchId, projectId)
                .orElseThrow(() -> new BranchNotFoundException(branchId));
    }

    public Branch activeBranch(Project project) {
        if (project.getActiveBranchId() == null) ensureDefaultBranch(project);
        return branchRepository.findByBranchIdAndProjectId(project.getActiveBranchId(), project.getId())
                .orElseGet(() -> ensureDefaultBranch(project));
    }

    @Transactional(readOnly = true)
    public List<SnapshotFile> filesFor(VersionCommit commit) {
        return commit == null ? List.of()
                : snapshotFileRepository.findAllByVersionCommitCommitIdOrderByRelativePathAsc(commit.getCommitId());
    }

    @Transactional(readOnly = true)
    public void ensureWorkspaceClean(Long projectId, VersionCommit head) {
        Path workspace = workspaceService.workspaceDirectory(projectId, true);
        List<WorkspaceService.WorkspaceFile> workspaceFiles = workspaceService.inspectWorkspace(projectId);
        List<SnapshotFile> committedFiles = filesFor(head);
        if (workspaceFiles.size() != committedFiles.size()) {
            throw new ResourceConflictException("Commit or discard uncommitted workspace changes before switching branches");
        }
        Map<String, String> expected = new HashMap<>();
        for (SnapshotFile file : committedFiles) expected.put(file.getRelativePath(), file.getContentHash());
        try {
            for (WorkspaceService.WorkspaceFile file : workspaceFiles) {
                String path = RelativePath.normalize(file.relativePath());
                String expectedHash = expected.remove(path);
                Path absolute = workspace.resolve(path).normalize();
                if (expectedHash == null || !Files.isRegularFile(absolute, LinkOption.NOFOLLOW_LINKS)
                        || !expectedHash.equals(Sha256.hash(Files.readAllBytes(absolute)))) {
                    throw new ResourceConflictException(
                            "Commit or discard uncommitted workspace changes before switching branches"
                    );
                }
            }
        } catch (IOException exception) {
            throw new com.versionx.exception.StorageException("Unable to validate workspace changes", exception);
        }
        if (!expected.isEmpty()) {
            throw new ResourceConflictException("Commit or discard uncommitted workspace changes before switching branches");
        }
    }

    public void validateCommitProject(VersionCommit commit, Long projectId) {
        if (commit != null && !commit.getProject().getId().equals(projectId)) {
            throw new ResourceConflictException("Branch head commit must belong to this project");
        }
    }

    private void validateName(String name) {
        if (!VALID_NAME.matcher(name).matches()
                || name.endsWith(".") || name.endsWith("/")
                || name.contains("..") || name.contains("//")
                || name.contains("@{") || name.equalsIgnoreCase("HEAD")) {
            throw new ResourceConflictException("Branch name is invalid");
        }
    }

    private String commitId(VersionCommit commit) {
        return commit == null ? null : commit.getCommitId();
    }
}
