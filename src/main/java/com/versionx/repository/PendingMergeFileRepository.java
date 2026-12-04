package com.versionx.repository;

import com.versionx.entity.PendingMergeFile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PendingMergeFileRepository extends JpaRepository<PendingMergeFile, Long> {

    List<PendingMergeFile> findAllByPendingMergePendingMergeIdOrderByRelativePathAsc(String pendingMergeId);

    Optional<PendingMergeFile> findByPendingMergePendingMergeIdAndRelativePath(
            String pendingMergeId,
            String relativePath
    );

    long countByPendingMergePendingMergeIdAndConflictTrueAndResolvedFalse(String pendingMergeId);
}
