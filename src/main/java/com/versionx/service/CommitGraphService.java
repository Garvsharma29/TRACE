package com.versionx.service;

import com.versionx.entity.VersionCommit;
import com.versionx.repository.VersionCommitRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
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
        return reachableCommitsFromHeads(List.of(headCommitId), projectId);
    }

    @Transactional(readOnly = true)
    public List<VersionCommit> reachableCommitsFromHeads(Collection<String> headCommitIds, Long projectId) {
        if (headCommitIds.isEmpty()) return List.of();
        List<VersionCommit> projectCommits = commitRepository.findAllByProjectId(projectId);
        Map<String, VersionCommit> commits = new HashMap<>();
        for (VersionCommit commit : projectCommits) commits.put(commit.getCommitId(), commit);
        Set<String> reachable = new HashSet<>();
        for (String headCommitId : headCommitIds) {
            if (headCommitId != null) {
                reachable.addAll(ancestorDistances(headCommitId, commits).keySet());
            }
        }

        Map<String, Integer> childCounts = new HashMap<>();
        for (String id : reachable) childCounts.put(id, 0);
        for (String id : reachable) {
            VersionCommit commit = commits.get(id);
            if (commit.getFirstParent() != null && reachable.contains(commit.getFirstParent().getCommitId())) {
                childCounts.compute(commit.getFirstParent().getCommitId(), (ignored, count) -> count + 1);
            }
            if (commit.getSecondParent() != null && reachable.contains(commit.getSecondParent().getCommitId())) {
                childCounts.compute(commit.getSecondParent().getCommitId(), (ignored, count) -> count + 1);
            }
        }

        Comparator<VersionCommit> newestFirst = Comparator
                .comparing(VersionCommit::getCreatedAt, Comparator.reverseOrder())
                .thenComparing(VersionCommit::getCommitId);
        PriorityQueue<VersionCommit> ready = new PriorityQueue<>(newestFirst);
        for (String id : reachable) {
            if (childCounts.get(id) == 0) ready.add(commits.get(id));
        }

        List<VersionCommit> ordered = new ArrayList<>(reachable.size());
        while (!ready.isEmpty()) {
            VersionCommit commit = ready.remove();
            ordered.add(commit);
            VersionCommit[] parents = {commit.getFirstParent(), commit.getSecondParent()};
            for (VersionCommit parent : parents) {
                if (parent == null || !reachable.contains(parent.getCommitId())) continue;
                int remainingChildren = childCounts.compute(parent.getCommitId(),
                        (ignored, count) -> count - 1);
                if (remainingChildren == 0) ready.add(parent);
            }
        }
        if (ordered.size() != reachable.size()) {
            return projectCommits.stream()
                    .filter(commit -> reachable.contains(commit.getCommitId()))
                    .sorted(newestFirst)
                    .toList();
        }
        return List.copyOf(ordered);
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
