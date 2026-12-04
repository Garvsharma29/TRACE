package com.versionx.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "branches", uniqueConstraints = {
        @UniqueConstraint(name = "uk_branches_project_name", columnNames = {"project_id", "name"})
})
public class Branch {

    @Id
    @Column(name = "branch_id", nullable = false, length = 36, updatable = false)
    private String branchId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false, updatable = false)
    private Project project;

    @Column(nullable = false, length = 120)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "head_commit_id")
    private VersionCommit headCommit;

    @Column(name = "default_branch", nullable = false)
    private boolean defaultBranch;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected Branch() {
    }

    public Branch(Project project, String name, VersionCommit headCommit, boolean defaultBranch) {
        this.branchId = UUID.randomUUID().toString();
        this.project = project;
        this.name = name;
        this.headCommit = headCommit;
        this.defaultBranch = defaultBranch;
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public void moveHead(VersionCommit headCommit) {
        if (headCommit != null && !headCommit.getProject().getId().equals(project.getId())) {
            throw new IllegalArgumentException("Branch head must belong to the same project");
        }
        this.headCommit = headCommit;
    }

    public String getBranchId() {
        return branchId;
    }

    public Project getProject() {
        return project;
    }

    public String getName() {
        return name;
    }

    public VersionCommit getHeadCommit() {
        return headCommit;
    }

    public boolean isDefaultBranch() {
        return defaultBranch;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
