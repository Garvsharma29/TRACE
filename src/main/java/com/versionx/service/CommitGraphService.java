package com.versionx.service;

import com.versionx.entity.VersionCommit;
import com.versionx.repository.VersionCommitRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class CommitGraphService {

    private final VersionCommitRepository commitRepository;

    public CommitGraphService(VersionCommitRepository commitRepository) {
        this.commitRepository = commitRepository;
    }

    @Transactional(readOnly = true)
    public VersionCommit bestCommonAncestor(VersionCommit first, VersionCommit second, Long projectId) {
        if (first == null || second == null) return null;
        Map<String, VersionCommit> commits = commitsById(projectId);
        Map<String, Integer> firstDistances = ancestorDistances(first.getCommitId(), commits);
        Map<String, Integer> secondDistances = ancestorDistances(second.getCommitId(), commits);
        return firstDistances.keySet().stream()
                .filter(secondDistances::containsKey)
                .map(commits::get)
                .filter(java.util.Objects::nonNull)
                .min(Comparator
                        .comparingInt((VersionCommit commit) ->
                                firstDistances.get(commit.getCommitId()) + secondDistances.get(commit.getCommitId()))
                        .thenComparingInt(commit -> Math.max(
                                firstDistances.get(commit.getCommitId()),
                                secondDistances.get(commit.getCommitId())
                        ))
                        .thenComparing(VersionCommit::getCreatedAt, Comparator.reverseOrder()))
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public boolean isAncestor(String possibleAncestor, String commitId, Long projectId) {
        if (possibleAncestor == null || commitId == null) return false;
        return ancestorDistances(commitId, commitsById(projectId)).containsKey(possibleAncestor);
    }

    @Transactional(readOnly = true)
    public List<VersionCommit> reachableCommits(String headCommitId, Long projectId) {
        if (headCommitId == null) return List.of();
        Map<String, VersionCommit> commits = commitsById(projectId);
        Set<String> reachable = ancestorDistances(headCommitId, commits).keySet();
        return commitRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId).stream()
                .filter(commit -> reachable.contains(commit.getCommitId()))
                .toList();
    }

    private Map<String, VersionCommit> commitsById(Long projectId) {
        Map<String, VersionCommit> commits = new HashMap<>();
        for (VersionCommit commit : commitRepository.findAllByProjectId(projectId)) {
            commits.put(commit.getCommitId(), commit);
        }
        return commits;
    }

    private Map<String, Integer> ancestorDistances(String startId, Map<String, VersionCommit> commits) {
        Map<String, Integer> distances = new HashMap<>();
        ArrayDeque<String> queue = new ArrayDeque<>();
        queue.add(startId);
        distances.put(startId, 0);
        while (!queue.isEmpty()) {
            String id = queue.removeFirst();
            VersionCommit commit = commits.get(id);
            if (commit == null) continue;
            List<VersionCommit> parents = new ArrayList<>(2);
            if (commit.getFirstParent() != null) parents.add(commit.getFirstParent());
            if (commit.getSecondParent() != null) parents.add(commit.getSecondParent());
            for (VersionCommit parent : parents) {
                if (!distances.containsKey(parent.getCommitId())) {
                    distances.put(parent.getCommitId(), distances.get(id) + 1);
                    queue.addLast(parent.getCommitId());
                }
            }
        }
        return distances;
    }
}
