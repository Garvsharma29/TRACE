package com.versionx.service;

import com.versionx.dto.ProjectFileContentResponse;
import com.versionx.dto.ProjectFileRequest;
import com.versionx.dto.ProjectFileResponse;
import com.versionx.entity.Project;
import com.versionx.exception.ProjectNotFoundException;
import com.versionx.exception.ResourceConflictException;
import com.versionx.exception.ResourceNotFoundException;
import com.versionx.exception.StorageException;
import com.versionx.repository.ProjectRepository;
import com.versionx.util.RelativePath;
import com.versionx.util.Sha256;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

@Service
public class WorkspaceService {

    private static final Logger LOGGER = LoggerFactory.getLogger(WorkspaceService.class);

    private final ProjectRepository projectRepository;
    private final ProjectOperationLock operationLock;
    private final Path workspaceRoot;

    public WorkspaceService(
            ProjectRepository projectRepository,
            ProjectOperationLock operationLock,
            @Value("${versionx.workspace-root:./workspace/projects}") String workspaceRoot
    ) {
        this.projectRepository = projectRepository;
        this.operationLock = operationLock;
        this.workspaceRoot = Path.of(workspaceRoot).toAbsolutePath().normalize();
    }

    public ProjectFileResponse create(Long projectId, ProjectFileRequest request) {
        return operationLock.execute(projectId, () -> {
            Path file = resolveWorkspaceFile(projectId, request.path(), true);
            byte[] content = request.content().getBytes(StandardCharsets.UTF_8);
            try {
                Files.createDirectories(file.getParent());
                Files.write(file, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                return new ProjectFileResponse(RelativePath.normalize(request.path()), content.length, Sha256.hash(content));
            } catch (FileAlreadyExistsException exception) {
                throw new ResourceConflictException("A file already exists at " + request.path());
            } catch (IOException exception) {
                throw storageFailure("create workspace file", exception);
            }
        });
    }

    public List<ProjectFileResponse> list(Long projectId) {
        return operationLock.execute(projectId, () -> {
            Path directory = workspaceDirectory(projectId, true);
            try (Stream<Path> paths = Files.walk(directory)) {
                List<ProjectFileResponse> files = new ArrayList<>();
                for (Path path : paths.sorted().toList()) {
                    if (path.equals(directory)) {
                        continue;
                    }
                    rejectSymbolicLink(path);
                    if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                        byte[] bytes = Files.readAllBytes(path);
                        files.add(new ProjectFileResponse(
                                toRelativeString(directory, path),
                                bytes.length,
                                Sha256.hash(bytes)
                        ));
                    }
                }
                return List.copyOf(files);
            } catch (IOException exception) {
                throw storageFailure("list workspace files", exception);
            }
        });
    }

    public ProjectFileContentResponse read(Long projectId, String requestedPath) {
        return operationLock.execute(projectId, () -> {
            Path file = resolveWorkspaceFile(projectId, requestedPath, false);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new ResourceNotFoundException("File not found: " + requestedPath);
            }
            try {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                return new ProjectFileContentResponse(RelativePath.normalize(requestedPath), content);
            } catch (IOException exception) {
                throw storageFailure("read workspace file", exception);
            }
        });
    }

    public ProjectFileResponse update(Long projectId, String requestedPath, ProjectFileRequest request) {
        return operationLock.execute(projectId, () -> {
            String relativePath = RelativePath.normalize(requestedPath);
            if (!relativePath.equals(RelativePath.normalize(request.path()))) {
                throw new ResourceConflictException("The request path must match the file path");
            }
            Path file = resolveWorkspaceFile(projectId, relativePath, false);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new ResourceNotFoundException("File not found: " + relativePath);
            }

            Path temporary = file.resolveSibling(".versionx-update-" + java.util.UUID.randomUUID());
            byte[] content = request.content().getBytes(StandardCharsets.UTF_8);
            try {
                Files.write(temporary, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                try {
                    Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException exception) {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                }
                return new ProjectFileResponse(relativePath, content.length, Sha256.hash(content));
            } catch (IOException exception) {
                deleteTemporary(temporary);
                throw storageFailure("update workspace file", exception);
            }
        });
    }

    public void delete(Long projectId, String requestedPath) {
        operationLock.execute(projectId, () -> {
            Path directory = workspaceDirectory(projectId, false);
            Path file = resolveWorkspaceFile(projectId, requestedPath, false);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new ResourceNotFoundException("File not found: " + requestedPath);
            }
            try {
                Files.delete(file);
                Path parent = file.getParent();
                while (parent != null && !parent.equals(directory) && parent.startsWith(directory)) {
                    try (Stream<Path> children = Files.list(parent)) {
                        if (children.findAny().isPresent()) {
                            break;
                        }
                    }
                    Files.delete(parent);
                    parent = parent.getParent();
                }
                return null;
            } catch (IOException exception) {
                throw storageFailure("delete workspace file", exception);
            }
        });
    }

    public Path workspaceDirectory(Long projectId, boolean create) {
        requireProject(projectId);
        Path projectDirectory = workspaceRoot.resolve(projectId.toString()).normalize();
        if (!projectDirectory.startsWith(workspaceRoot)) {
            throw new StorageException("Resolved project workspace escaped the configured workspace root");
        }
        try {
            if (create) {
                Files.createDirectories(workspaceRoot);
                rejectSymbolicLink(workspaceRoot);
                rejectSymbolicLink(projectDirectory);
                Files.createDirectories(projectDirectory);
            } else if (!Files.exists(projectDirectory, LinkOption.NOFOLLOW_LINKS)) {
                throw new ResourceNotFoundException("Project workspace does not exist");
            }
            rejectSymbolicLink(projectDirectory);
            if (!Files.isDirectory(projectDirectory, LinkOption.NOFOLLOW_LINKS)) {
                throw new StorageException("Project workspace is not a directory");
            }
            return projectDirectory;
        } catch (IOException exception) {
            throw storageFailure("access project workspace", exception);
        }
    }

    public Path resolveWorkspaceFile(Long projectId, String requestedPath, boolean createWorkspace) {
        String relativePath = RelativePath.normalize(requestedPath);
        Path directory = workspaceDirectory(projectId, createWorkspace);
        Path file = directory.resolve(relativePath).normalize();
        if (!file.startsWith(directory)) {
            throw new StorageException("Resolved file escaped the project workspace");
        }
        rejectExistingSymbolicLinks(directory, file);
        return file;
    }

    public List<WorkspaceFile> inspectWorkspace(Long projectId) {
        Path directory = workspaceDirectory(projectId, true);
        try (Stream<Path> paths = Files.walk(directory)) {
            List<WorkspaceFile> files = new ArrayList<>();
            for (Path path : paths.sorted().toList()) {
                if (path.equals(directory)) {
                    continue;
                }
                rejectSymbolicLink(path);
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    files.add(new WorkspaceFile(path, toRelativeString(directory, path), attributes));
                }
            }
            return List.copyOf(files);
        } catch (IOException exception) {
            throw storageFailure("inspect project workspace", exception);
        }
    }

    public void requireProject(Long projectId) {
        if (!projectRepository.existsById(projectId)) {
            throw new ProjectNotFoundException(projectId);
        }
    }

    public Path getWorkspaceRoot() {
        return workspaceRoot;
    }

    public void removeProjectWorkspace(Long projectId) {
        operationLock.execute(projectId, () -> {
            Path directory = workspaceRoot.resolve(projectId.toString()).normalize();
            if (!directory.startsWith(workspaceRoot)) {
                throw new StorageException("Project workspace escaped the configured workspace root");
            }
            if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
                return null;
            }
            WorkspaceService.rejectSymbolicLink(directory);
            deleteTree(directory);
            return null;
        });
    }

    public static String toRelativeString(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    public static void rejectSymbolicLink(Path path) {
        if (Files.isSymbolicLink(path)) {
            throw new StorageException("Symbolic links are not allowed in project storage");
        }
    }

    public static void rejectExistingSymbolicLinks(Path root, Path path) {
        Path current = root;
        rejectSymbolicLink(current);
        for (Path segment : root.relativize(path)) {
            current = current.resolve(segment);
            rejectSymbolicLink(current);
        }
    }

    private void deleteTemporary(Path temporary) {
        try {
            Files.deleteIfExists(temporary);
        } catch (IOException exception) {
            LOGGER.error("Unable to remove temporary workspace file {}", temporary, exception);
        }
    }

    private void deleteTree(Path directory) {
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                rejectSymbolicLink(path);
                Files.delete(path);
            }
        } catch (IOException exception) {
            throw storageFailure("remove project workspace", exception);
        }
    }

    private StorageException storageFailure(String operation, IOException exception) {
        LOGGER.error("Unable to {} in workspace root {}", operation, workspaceRoot, exception);
        return new StorageException("Unable to " + operation, exception);
    }

    public record WorkspaceFile(Path absolutePath, String relativePath, BasicFileAttributes attributes) {
    }
}
