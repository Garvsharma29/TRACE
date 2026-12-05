package com.versionx.service;

import com.versionx.dto.ProjectRequest;
import com.versionx.dto.ProjectResponse;
import com.versionx.entity.Project;
import com.versionx.exception.DuplicateProjectNameException;
import com.versionx.exception.ProjectNotFoundException;
import com.versionx.repository.ProjectRepository;
import com.versionx.repository.BranchRepository;
import com.versionx.repository.PendingMergeRepository;
import com.versionx.repository.VersionCommitRepository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final BranchService branchService;
    private final WorkspaceService workspaceService;
    private final SnapshotStorageService snapshotStorageService;
    private final ProjectOperationLock operationLock;
    private final BranchRepository branchRepository;
    private final PendingMergeRepository pendingMergeRepository;
    private final VersionCommitRepository commitRepository;
    private final TransactionTemplate transactionTemplate;

    public ProjectService(
            ProjectRepository projectRepository,
            BranchService branchService,
            WorkspaceService workspaceService,
            SnapshotStorageService snapshotStorageService,
            ProjectOperationLock operationLock,
            BranchRepository branchRepository,
            PendingMergeRepository pendingMergeRepository,
            VersionCommitRepository commitRepository,
            PlatformTransactionManager transactionManager
    ) {
        this.projectRepository = projectRepository;
        this.branchService = branchService;
        this.workspaceService = workspaceService;
        this.snapshotStorageService = snapshotStorageService;
        this.operationLock = operationLock;
        this.branchRepository = branchRepository;
        this.pendingMergeRepository = pendingMergeRepository;
        this.commitRepository = commitRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional
    public ProjectResponse create(ProjectRequest request) {
        String name = request.name().trim();
        if (projectRepository.existsByName(name)) {
            throw new DuplicateProjectNameException(name);
        }

        Project project = projectRepository.save(new Project(name, request.description()));
        branchService.ensureDefaultBranch(project);
        return ProjectResponse.from(project);
    }

    @Transactional(readOnly = true)
    public List<ProjectResponse> findAll() {
        return projectRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(ProjectResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ProjectResponse findById(Long projectId) {
        return ProjectResponse.from(getProject(projectId));
    }

    @Transactional
    public ProjectResponse update(Long projectId, ProjectRequest request) {
        Project project = getProject(projectId);
        String name = request.name().trim();
        if (projectRepository.existsByNameAndIdNot(name, projectId)) {
            throw new DuplicateProjectNameException(name);
        }

        project.updateDetails(name, request.description());
        return ProjectResponse.from(project);
    }

    public void delete(Long projectId) {
        operationLock.execute(projectId, () -> {
            transactionTemplate.executeWithoutResult(status -> {
                Project project = getProject(projectId);
                pendingMergeRepository.deleteAll(pendingMergeRepository.findAllByProjectId(projectId));
                branchRepository.deleteAllByProjectId(projectId);
                commitRepository.clearParentReferencesForProject(projectId);
                commitRepository.deleteAllByProjectId(projectId);
                projectRepository.delete(project);
            });
            RuntimeException cleanupFailure = null;
            try {
                workspaceService.removeProjectWorkspace(projectId);
            } catch (RuntimeException exception) {
                cleanupFailure = exception;
            }
            try {
                snapshotStorageService.removeProjectSnapshots(projectId);
            } catch (RuntimeException exception) {
                if (cleanupFailure == null) {
                    cleanupFailure = exception;
                } else {
                    cleanupFailure.addSuppressed(exception);
                }
            }
            if (cleanupFailure != null) {
                throw cleanupFailure;
            }
            return null;
        });
    }

    private Project getProject(Long projectId) {
        return projectRepository.findById(projectId)
                .orElseThrow(() -> new ProjectNotFoundException(projectId));
    }
}
