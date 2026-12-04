package com.versionx.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "pending_merge_files", uniqueConstraints = {
        @UniqueConstraint(name = "uk_pending_merge_file_path", columnNames = {"pending_merge_id", "relative_path"})
})
public class PendingMergeFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pending_merge_id", nullable = false, updatable = false)
    private PendingMerge pendingMerge;

    @Column(name = "relative_path", nullable = false, length = 1000, updatable = false)
    private String relativePath;

    @Column(nullable = false)
    private boolean conflict;

    @Column(name = "conflict_type", length = 40)
    private String conflictType;

    @Column(nullable = false)
    private boolean resolved;

    @Column(name = "resolution_strategy", length = 20)
    private String resolutionStrategy;

    @Lob
    @Column(name = "resolved_content")
    private byte[] resolvedContent;

    protected PendingMergeFile() {
    }

    public PendingMergeFile(
            PendingMerge pendingMerge,
            String relativePath,
            byte[] resolvedContent,
            boolean conflict,
            String conflictType
    ) {
        this.pendingMerge = pendingMerge;
        this.relativePath = relativePath;
        this.resolvedContent = resolvedContent;
        this.conflict = conflict;
        this.conflictType = conflictType;
        this.resolved = !conflict;
    }

    public void resolve(String strategy, byte[] content) {
        this.resolutionStrategy = strategy;
        this.resolvedContent = content;
        this.resolved = true;
    }

    public Long getId() {
        return id;
    }

    public PendingMerge getPendingMerge() {
        return pendingMerge;
    }

    public String getRelativePath() {
        return relativePath;
    }

    public boolean isConflict() {
        return conflict;
    }

    public String getConflictType() {
        return conflictType;
    }

    public boolean isResolved() {
        return resolved;
    }

    public String getResolutionStrategy() {
        return resolutionStrategy;
    }

    public byte[] getResolvedContent() {
        return resolvedContent == null ? null : resolvedContent.clone();
    }
}
