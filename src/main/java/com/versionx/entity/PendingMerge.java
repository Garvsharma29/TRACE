package com.versionx.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "pending_merges", uniqueConstraints = {
        @UniqueConstraint(name = "uk_pending_merge_target", columnNames = "target_branch_id")
})
public class PendingMerge {

    @Id
    @Column(name = "pending_merge_id", nullable = false, length = 36, updatable = false)
    private String pendingMergeId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false, updatable = false)
    private Project project;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_branch_id", nullable = false, updatable = false)
    private Branch sourceBranch;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "target_branch_id", nullable = false, updatable = false)
    private Branch targetBranch;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "base_commit_id", updatable = false)
    private VersionCommit baseCommit;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_head_id", nullable = false, updatable = false)
    private VersionCommit sourceHead;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_head_id", updatable = false)
    private VersionCommit targetHead;

    @Column(nullable = false, length = 500, updatable = false)
    private String message;

    @Column(length = 120, updatable = false)
    private String author;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @OneToMany(mappedBy = "pendingMerge", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<PendingMergeFile> files = new ArrayList<>();

    protected PendingMerge() {
    }

    public PendingMerge(
            Project project,
            Branch sourceBranch,
            Branch targetBranch,
            VersionCommit baseCommit,
            VersionCommit sourceHead,
            VersionCommit targetHead,
            String message
    ) {
        this(project, sourceBranch, targetBranch, baseCommit, sourceHead, targetHead, message, null);
    }

    public PendingMerge(
            Project project,
            Branch sourceBranch,
            Branch targetBranch,
            VersionCommit baseCommit,
            VersionCommit sourceHead,
            VersionCommit targetHead,
            String message,
            String author
    ) {
        this.pendingMergeId = UUID.randomUUID().toString();
        this.project = project;
        this.sourceBranch = sourceBranch;
        this.targetBranch = targetBranch;
        this.baseCommit = baseCommit;
        this.sourceHead = sourceHead;
        this.targetHead = targetHead;
        this.message = message;
        this.author = author;
        this.createdAt = Instant.now();
    }

    public String getPendingMergeId() {
        return pendingMergeId;
    }

    public Project getProject() {
        return project;
    }

    public Branch getSourceBranch() {
        return sourceBranch;
    }

    public Branch getTargetBranch() {
        return targetBranch;
    }

    public VersionCommit getBaseCommit() {
        return baseCommit;
    }

    public VersionCommit getSourceHead() {
        return sourceHead;
    }

    public VersionCommit getTargetHead() {
        return targetHead;
    }

    public String getMessage() {
        return message;
    }

    public String getAuthor() {
        return author;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
