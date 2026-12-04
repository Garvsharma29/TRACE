package com.versionx.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "snapshot_files", uniqueConstraints = {
        @UniqueConstraint(name = "uk_snapshot_files_commit_path", columnNames = {"commit_id", "relative_path"})
})
public class SnapshotFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "commit_id", nullable = false, updatable = false)
    private VersionCommit versionCommit;

    @Column(name = "relative_path", nullable = false, length = 1000, updatable = false)
    private String relativePath;

    @Column(nullable = false, length = 64, updatable = false)
    private String contentHash;

    @Column(nullable = false, length = 2000, updatable = false)
    private String storagePath;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private long size;

    protected SnapshotFile() {
    }

    public SnapshotFile(
            VersionCommit versionCommit,
            String relativePath,
            String contentHash,
            String storagePath,
            long size
    ) {
        this.versionCommit = versionCommit;
        this.relativePath = relativePath;
        this.contentHash = contentHash;
        this.storagePath = storagePath;
        this.size = size;
    }

    public Long getId() {
        return id;
    }

    public VersionCommit getVersionCommit() {
        return versionCommit;
    }

    public String getRelativePath() {
        return relativePath;
    }

    public String getContentHash() {
        return contentHash;
    }

    public String getStoragePath() {
        return storagePath;
    }

    public long getSize() {
        return size;
    }
}
