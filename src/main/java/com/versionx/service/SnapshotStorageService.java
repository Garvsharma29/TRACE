package com.versionx.service;

import com.versionx.entity.SnapshotFile;
import com.versionx.exception.StorageException;
import com.versionx.util.RelativePath;
import com.versionx.util.Sha256;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class SnapshotStorageService {

    private static final Logger LOGGER = LoggerFactory.getLogger(SnapshotStorageService.class);

    private final WorkspaceService workspaceService;
    private final Path snapshotRoot;

    public SnapshotStorageService(
            WorkspaceService workspaceService,
            @Value("${versionx.snapshot-root:./storage}") String snapshotRoot
    ) {
        this.workspaceService = workspaceService;
        this.snapshotRoot = Path.of(snapshotRoot).toAbsolutePath().normalize();
    }

    public CapturedSnapshot capture(Long projectId, String commitId) {
        Path projectDirectory = snapshotRoot.resolve("projects").resolve(projectId.toString()).normalize();
        Path commitsDirectory = projectDirectory.resolve("commits");
        Path commitDirectory = commitsDirectory.resolve(commitId);
        boolean created = false;
        try {
            createDirectoriesSafely(commitsDirectory);
            Files.createDirectory(commitDirectory);
            created = true;

            List<WorkspaceService.WorkspaceFile> initialFiles = workspaceService.inspectWorkspace(projectId);
            List<SnapshotEntry> entries = new ArrayList<>();
            for (WorkspaceService.WorkspaceFile source : initialFiles) {
                String relativePath = RelativePath.normalize(source.relativePath());
                Path snapshotFile = commitDirectory.resolve("files").resolve(relativePath).normalize();
                if (!snapshotFile.startsWith(commitDirectory)) {
                    throw new StorageException("Snapshot file path escaped its commit directory");
                }
                Files.createDirectories(snapshotFile.getParent());
                WorkspaceService.rejectExistingSymbolicLinks(commitDirectory, snapshotFile);

                MessageDigest digest = Sha256.newDigest();
                try (InputStream input = new DigestInputStream(
                        Files.newInputStream(source.absolutePath(), LinkOption.NOFOLLOW_LINKS),
                        digest
                ); OutputStream output = Files.newOutputStream(
                        snapshotFile,
                        StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE
                )) {
                    input.transferTo(output);
                }

                BasicFileAttributes currentAttributes = Files.readAttributes(
                        source.absolutePath(),
                        BasicFileAttributes.class,
                        LinkOption.NOFOLLOW_LINKS
                );
                if (!sameAttributes(source.attributes(), currentAttributes)) {
                    throw new StorageException("Workspace file changed while the commit snapshot was being captured: "
                            + relativePath);
                }
                entries.add(new SnapshotEntry(
                        relativePath,
                        HexFormat.of().formatHex(digest.digest()),
                        Files.size(snapshotFile),
                        snapshotRoot.relativize(snapshotFile).toString().replace('\\', '/')
                ));
            }

            List<WorkspaceService.WorkspaceFile> finalFiles = workspaceService.inspectWorkspace(projectId);
            if (!sameInventory(initialFiles, finalFiles)) {
                throw new StorageException("Project files changed while the commit snapshot was being captured");
            }

            entries.sort(Comparator.comparing(SnapshotEntry::relativePath));
            return new CapturedSnapshot(commitDirectory, List.copyOf(entries), snapshotHash(entries));
        } catch (IOException exception) {
            LOGGER.error("Unable to capture snapshot for project {} and commit {}", projectId, commitId, exception);
            if (created) {
                deleteTreeQuietly(commitDirectory);
            }
            throw new StorageException("Unable to capture project snapshot", exception);
        } catch (RuntimeException exception) {
            if (created) {
                deleteTreeQuietly(commitDirectory);
            }
            throw exception;
        }
    }

    public CapturedSnapshot captureContents(Long projectId, String commitId, Map<String, byte[]> contents) {
        Path projectDirectory = snapshotRoot.resolve("projects").resolve(projectId.toString()).normalize();
        Path commitDirectory = projectDirectory.resolve("commits").resolve(commitId).normalize();
        boolean created = false;
        try {
            createDirectoriesSafely(commitDirectory.getParent());
            Files.createDirectory(commitDirectory);
            created = true;
            List<SnapshotEntry> entries = new ArrayList<>();
            for (Map.Entry<String, byte[]> item : new TreeMap<>(contents).entrySet()) {
                String relativePath = RelativePath.normalize(item.getKey());
                byte[] content = item.getValue();
                if (content == null) {
                    throw new StorageException("Snapshot content cannot be null for " + relativePath);
                }
                Path snapshotFile = commitDirectory.resolve("files").resolve(relativePath).normalize();
                if (!snapshotFile.startsWith(commitDirectory)) {
                    throw new StorageException("Snapshot file path escaped its commit directory");
                }
                createDirectoriesSafely(snapshotFile.getParent());
                Files.write(snapshotFile, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                entries.add(new SnapshotEntry(
                        relativePath,
                        Sha256.hash(content),
                        content.length,
                        snapshotRoot.relativize(snapshotFile).toString().replace('\\', '/')
                ));
            }
            return new CapturedSnapshot(commitDirectory, List.copyOf(entries), snapshotHash(entries));
        } catch (IOException | RuntimeException exception) {
            if (created) deleteTreeQuietly(commitDirectory);
            if (exception instanceof StorageException storageException) throw storageException;
            LOGGER.error("Unable to capture merged snapshot for project {} and commit {}", projectId, commitId, exception);
            throw new StorageException("Unable to capture merged snapshot", exception);
        }
    }

    public byte[] readSnapshotFile(SnapshotFile snapshotFile) {
        Path file = resolveStoredPath(snapshotFile.getStoragePath());
        try {
            WorkspaceService.rejectExistingSymbolicLinks(snapshotRoot, file);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new StorageException("Snapshot content is missing for " + snapshotFile.getRelativePath());
            }
            byte[] content = Files.readAllBytes(file);
            if (!Sha256.hash(content).equals(snapshotFile.getContentHash())) {
                throw new StorageException("Snapshot content hash mismatch for " + snapshotFile.getRelativePath());
            }
            return content;
        } catch (IOException exception) {
            LOGGER.error("Unable to read immutable snapshot file {}", snapshotFile.getStoragePath(), exception);
            throw new StorageException("Unable to read snapshot content", exception);
        }
    }

    public void requireSnapshot(Long projectId, String commitId) {
        Path commitDirectory = snapshotRoot.resolve("projects")
                .resolve(projectId.toString())
                .resolve("commits")
                .resolve(commitId)
                .normalize();
        if (!commitDirectory.startsWith(snapshotRoot)) {
            throw new StorageException("Snapshot path escaped the configured storage root");
        }
        WorkspaceService.rejectExistingSymbolicLinks(snapshotRoot, commitDirectory);
        if (!Files.isDirectory(commitDirectory, LinkOption.NOFOLLOW_LINKS)) {
            throw new StorageException("Snapshot directory is missing for commit " + commitId);
        }
    }

    public void restore(Long projectId, List<SnapshotFile> snapshotFiles) {
        Path workspaceRoot = workspaceService.getWorkspaceRoot();
        Path target = workspaceService.workspaceDirectory(projectId, true);
        Path staged = workspaceRoot.resolve(".restore-" + projectId + "-" + UUID.randomUUID()).normalize();
        Path backup = workspaceRoot.resolve(".backup-" + projectId + "-" + UUID.randomUUID()).normalize();
        boolean oldWorkspaceMoved = false;
        boolean newWorkspaceInstalled = false;
        try {
            Files.createDirectory(staged);
            for (SnapshotFile snapshotFile : snapshotFiles) {
                String relativePath = RelativePath.normalize(snapshotFile.getRelativePath());
                Path destination = staged.resolve(relativePath).normalize();
                if (!destination.startsWith(staged)) {
                    throw new StorageException("Restore file path escaped the staged workspace");
                }
                Files.createDirectories(destination.getParent());
                byte[] content = readSnapshotFile(snapshotFile);
                Files.write(destination, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            }

            moveDirectory(target, backup);
            oldWorkspaceMoved = true;
            moveDirectory(staged, target);
            newWorkspaceInstalled = true;
            deleteTree(backup);
        } catch (IOException exception) {
            LOGGER.error("Unable to restore commit into workspace for project {}", projectId, exception);
            throw new StorageException("Unable to restore project workspace", exception);
        } finally {
            if (!newWorkspaceInstalled && oldWorkspaceMoved) {
                try {
                    moveDirectory(backup, target);
                } catch (IOException rollbackException) {
                    LOGGER.error("Unable to roll back workspace after failed restore for project {}", projectId,
                            rollbackException);
                }
            }
            deleteTreeQuietly(staged);
            if (newWorkspaceInstalled) {
                deleteTreeQuietly(backup);
            }
        }
    }

    public void removeSnapshot(Path directory) {
        try {
            if (!directory.normalize().startsWith(snapshotRoot)) {
                throw new StorageException("Refusing to remove data outside the configured snapshot root");
            }
            deleteTree(directory);
        } catch (IOException exception) {
            LOGGER.error("Unable to remove incomplete snapshot directory {}", directory, exception);
            throw new StorageException("Unable to remove incomplete snapshot data", exception);
        }
    }

    public void removeProjectSnapshots(Long projectId) {
        Path projectDirectory = snapshotRoot.resolve("projects").resolve(projectId.toString()).normalize();
        if (!projectDirectory.startsWith(snapshotRoot)) {
            throw new StorageException("Project snapshot path escaped the configured storage root");
        }
        if (!Files.exists(projectDirectory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        WorkspaceService.rejectExistingSymbolicLinks(snapshotRoot, projectDirectory);
        try {
            deleteTree(projectDirectory);
        } catch (IOException exception) {
            LOGGER.error("Unable to remove snapshot storage for project {}", projectId, exception);
            throw new StorageException("Unable to remove project snapshots", exception);
        }
    }

    public byte[] readSnapshotFile(String storagePath, String expectedHash, String relativePath) {
        Path file = resolveStoredPath(storagePath);
        try {
            WorkspaceService.rejectExistingSymbolicLinks(snapshotRoot, file);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new StorageException("Snapshot content is missing for " + relativePath);
            }
            byte[] content = Files.readAllBytes(file);
            if (!Sha256.hash(content).equals(expectedHash)) {
                throw new StorageException("Snapshot content hash mismatch for " + relativePath);
            }
            return content;
        } catch (IOException exception) {
            LOGGER.error("Unable to read immutable snapshot file {}", storagePath, exception);
            throw new StorageException("Unable to read snapshot content", exception);
        }
    }

    private Path resolveStoredPath(String storagePath) {
        String normalized = RelativePath.normalize(storagePath);
        Path file = snapshotRoot.resolve(normalized).normalize();
        if (!file.startsWith(snapshotRoot)) {
            throw new StorageException("Snapshot path escaped the configured storage root");
        }
        return file;
    }

    private void createDirectoriesSafely(Path directory) throws IOException {
        if (!directory.normalize().startsWith(snapshotRoot)) {
            throw new StorageException("Storage directory escaped the configured snapshot root");
        }
        Files.createDirectories(snapshotRoot);
        WorkspaceService.rejectSymbolicLink(snapshotRoot);
        Path current = snapshotRoot;
        for (Path segment : snapshotRoot.relativize(directory)) {
            current = current.resolve(segment);
            WorkspaceService.rejectSymbolicLink(current);
            if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                Files.createDirectory(current);
            } else if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                throw new StorageException("Snapshot storage path is not a directory");
            }
        }
    }

    private String snapshotHash(List<SnapshotEntry> entries) {
        MessageDigest digest = Sha256.newDigest();
        entries.stream()
                .sorted(Comparator.comparing(SnapshotEntry::relativePath))
                .forEach(entry -> {
                    digest.update(entry.relativePath().getBytes(StandardCharsets.UTF_8));
                    digest.update((byte) 0);
                    digest.update(entry.contentHash().getBytes(StandardCharsets.US_ASCII));
                    digest.update((byte) '\n');
                });
        return HexFormat.of().formatHex(digest.digest());
    }

    private boolean sameInventory(
            List<WorkspaceService.WorkspaceFile> first,
            List<WorkspaceService.WorkspaceFile> second
    ) {
        if (first.size() != second.size()) {
            return false;
        }
        Map<String, WorkspaceService.WorkspaceFile> secondByPath = second.stream()
                .collect(Collectors.toMap(WorkspaceService.WorkspaceFile::relativePath, Function.identity()));
        for (WorkspaceService.WorkspaceFile file : first) {
            WorkspaceService.WorkspaceFile other = secondByPath.get(file.relativePath());
            if (other == null || !sameAttributes(file.attributes(), other.attributes())) {
                return false;
            }
        }
        return true;
    }

    private boolean sameAttributes(BasicFileAttributes first, BasicFileAttributes second) {
        return first.isRegularFile() == second.isRegularFile()
                && first.size() == second.size()
                && first.lastModifiedTime().equals(second.lastModifiedTime())
                && java.util.Objects.equals(first.fileKey(), second.fileKey());
    }

    private void moveDirectory(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, target);
        }
    }

    private void deleteTree(Path directory) throws IOException {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }

    private void deleteTreeQuietly(Path directory) {
        try {
            if (directory.normalize().startsWith(workspaceService.getWorkspaceRoot())
                    || directory.normalize().startsWith(snapshotRoot)) {
                deleteTree(directory);
            }
        } catch (IOException exception) {
            LOGGER.error("Unable to clean temporary storage directory {}", directory, exception);
        }
    }

    public record SnapshotEntry(String relativePath, String contentHash, long size, String storagePath) {
    }

    public record CapturedSnapshot(Path directory, List<SnapshotEntry> files, String snapshotHash) {
    }
}
