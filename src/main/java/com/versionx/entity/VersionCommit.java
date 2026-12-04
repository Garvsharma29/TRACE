package com.versionx.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "version_commits", uniqueConstraints = {
        @UniqueConstraint(name = "uk_version_commits_commit_id", columnNames = "commit_id")
})
public class VersionCommit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false, updatable = false)
    private Project project;

    @Column(name = "commit_id", nullable = false, length = 36, updatable = false)
    private String commitId;

    @Column(nullable = false, length = 500, updatable = false)
    private String commitMessage;

    @Column(length = 120, updatable = false)
    private String author;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false, length = 64, updatable = false)
    private String snapshotHash;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "first_parent_id", updatable = false)
    private VersionCommit firstParent;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "second_parent_id", updatable = false)
    private VersionCommit secondParent;

    @OneToMany(mappedBy = "versionCommit", cascade = {CascadeType.PERSIST, CascadeType.REMOVE}, orphanRemoval = true)
    private List<SnapshotFile> snapshotFiles = new ArrayList<>();

    protected VersionCommit() {
    }

    public VersionCommit(Project project, String commitMessage, String snapshotHash) {
        this(project, UUID.randomUUID().toString(), commitMessage, snapshotHash);
    }

    public VersionCommit(Project project, String commitId, String commitMessage, String snapshotHash) {
        this(project, commitId, commitMessage, snapshotHash, null, null);
    }

    public VersionCommit(
            Project project,
            String commitId,
            String commitMessage,
            String snapshotHash,
            VersionCommit firstParent,
            VersionCommit secondParent
    ) {
        this(project, commitId, commitMessage, null, snapshotHash, firstParent, secondParent);
    }

    public VersionCommit(
            Project project,
            String commitId,
            String commitMessage,
            String author,
            String snapshotHash,
            VersionCommit firstParent,
            VersionCommit secondParent
    ) {
        this.project = project;
        this.commitId = commitId;
        this.commitMessage = commitMessage;
        this.author = author;
        this.snapshotHash = snapshotHash;
        this.firstParent = firstParent;
        this.secondParent = secondParent;
    }

    @PrePersist
    protected void onCreate() {
        createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getCommitId() {
        return commitId;
    }

    public Project getProject() {
        return project;
    }

    public String getCommitMessage() {
        return commitMessage;
    }

    public String getAuthor() {
        return author;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getSnapshotHash() {
        return snapshotHash;
    }

    public VersionCommit getFirstParent() {
        return firstParent;
    }

    public VersionCommit getSecondParent() {
        return secondParent;
    }

    public List<SnapshotFile> getSnapshotFiles() {
        return List.copyOf(snapshotFiles);
    }
}
