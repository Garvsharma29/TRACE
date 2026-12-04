package com.versionx.repository;

import com.versionx.entity.SnapshotFile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SnapshotFileRepository extends JpaRepository<SnapshotFile, Long> {

    List<SnapshotFile> findAllByVersionCommitId(Long commitId);

    List<SnapshotFile> findAllByVersionCommitCommitIdOrderByRelativePathAsc(String commitId);

    long countByVersionCommitId(Long commitId);
}
