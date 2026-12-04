package com.versionx.repository;

import com.versionx.entity.PendingMerge;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PendingMergeRepository extends JpaRepository<PendingMerge, String> {

    Optional<PendingMerge> findByTargetBranchBranchIdAndProjectId(String targetBranchId, Long projectId);

    boolean existsByTargetBranchBranchId(String targetBranchId);

    boolean existsBySourceBranchBranchId(String sourceBranchId);

    List<PendingMerge> findAllByProjectId(Long projectId);
}
