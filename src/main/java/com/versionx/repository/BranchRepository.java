package com.versionx.repository;

import com.versionx.entity.Branch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BranchRepository extends JpaRepository<Branch, String> {

    List<Branch> findAllByProjectIdOrderByNameAsc(Long projectId);

    void deleteAllByProjectId(Long projectId);

    Optional<Branch> findByBranchIdAndProjectId(String branchId, Long projectId);

    Optional<Branch> findByProjectIdAndNameIgnoreCase(Long projectId, String name);

    Optional<Branch> findFirstByProjectIdAndDefaultBranchTrue(Long projectId);

    long countByProjectId(Long projectId);
}
