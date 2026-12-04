package com.versionx.repository;

import com.versionx.entity.VersionCommit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Collection;

public interface VersionCommitRepository extends JpaRepository<VersionCommit, Long> {

    List<VersionCommit> findAllByProjectIdOrderByCreatedAtDesc(Long projectId);

    List<VersionCommit> findAllByProjectId(Long projectId);

    @Modifying
    @Transactional
    @Query("update VersionCommit commit set commit.firstParent = null, commit.secondParent = null")
    void clearAllParentReferences();

    @Modifying
    @Transactional
    @Query("update VersionCommit commit set commit.firstParent = null, commit.secondParent = null "
            + "where commit.project.id = :projectId")
    void clearParentReferencesForProject(@Param("projectId") Long projectId);

    void deleteAllByProjectId(Long projectId);

    Optional<VersionCommit> findByCommitIdAndProjectId(String commitId, Long projectId);

    List<VersionCommit> findAllByCommitIdIn(Collection<String> commitIds);
}
